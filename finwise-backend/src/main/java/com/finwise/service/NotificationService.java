package com.finwise.service;

import com.finwise.common.ApiException;
import com.finwise.common.PageMeta;
import com.finwise.common.Times;
import com.finwise.entity.Notification;
import com.finwise.entity.User;
import com.finwise.entity.UserPreference;
import com.finwise.repo.NotificationRepo;
import com.finwise.repo.UserPreferenceRepo;
import com.finwise.repo.UserRepo;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * NotificationService + DedupService + ChannelDispatcher (M6). Thông báo do Backend tạo; mỗi khóa chống trùng
 * (loại, đối tượng, kỳ, ngưỡng) chỉ phát một lần. Kênh: trong ứng dụng và/hoặc email theo tùy chọn người dùng.
 */
@Service
public class NotificationService {

    public static final List<String> TYPES = List.of("budget", "anomaly", "reminder", "low_balance");

    public record Target(String type, String id, String route) {
    }

    private final NotificationRepo repo;
    private final UserPreferenceRepo preferences;
    private final UserRepo users;
    private final MailService mail;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public NotificationService(NotificationRepo repo, UserPreferenceRepo preferences, UserRepo users, MailService mail,
                               JdbcTemplate jdbc, Clock clock) {
        this.repo = repo;
        this.preferences = preferences;
        this.users = users;
        this.mail = mail;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Tạo thông báo nếu khóa chống trùng chưa dùng. Trả true khi đã phát. */
    @Transactional
    public boolean publish(String userId, String dedupKey, String type, String severity, String title, String body, Target target) {
        if (dedupKey != null) {
            Integer used = jdbc.queryForObject("select count(*) from alert_events where user_id = ? and dedup_key = ?",
                    Integer.class, userId, dedupKey);
            if (used != null && used > 0) {
                return false;
            }
            jdbc.update("insert into alert_events (user_id, dedup_key, created_at) values (?, ?, ?)",
                    userId, dedupKey, Timestamp.from(clock.instant()));
        }
        UserPreference pref = preferences.findById(userId).orElseGet(UserPreference::new);
        if (pref.isNotifyInApp()) {
            Notification n = new Notification();
            n.setUserId(userId);
            n.setType(type);
            n.setSeverity(severity);
            n.setTitle(title);
            n.setBody(body);
            if (target != null) {
                n.setTargetType(target.type());
                n.setTargetId(target.id());
                n.setTargetRoute(target.route());
            }
            n.setCreatedAt(clock.instant());
            repo.save(n);
        }
        if (pref.isNotifyEmail()) {
            users.findById(userId).map(User::getEmail).ifPresent(email -> mail.alert(email, title, body));
        }
        return true;
    }

    /** Bỏ khóa chống trùng (ví dụ số dư đã vượt ngưỡng trở lại → lần giảm sau được báo tiếp). */
    public void clearDedup(String userId, String dedupKey) {
        jdbc.update("delete from alert_events where user_id = ? and dedup_key = ?", userId, dedupKey);
    }

    public Map<String, Object> view(Notification n) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", n.getId());
        m.put("type", n.getType());
        m.put("severity", n.getSeverity());
        m.put("title", n.getTitle());
        m.put("body", n.getBody());
        m.put("read", n.getReadAt() != null);
        m.put("createdAt", n.getCreatedAt());
        if (n.getTargetType() != null) {
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("type", n.getTargetType());
            t.put("id", n.getTargetId());
            t.put("route", n.getTargetRoute());
            m.put("target", t);
        } else {
            m.put("target", null);
        }
        return m;
    }

    // ---------- NOTI-01 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> list(String userId, String type, boolean unreadOnly, Integer page, Integer pageSize) {
        List<Notification> all = repo.findByUserIdOrderByCreatedAtDesc(userId);
        List<Notification> filtered = all.stream()
                .filter(n -> type == null || type.isBlank() || type.equals(n.getType()))
                .filter(n -> !unreadOnly || n.getReadAt() == null)
                .toList();
        PageMeta.Req req = PageMeta.req(page, pageSize, 20);
        List<Notification> slice = req.slice(filtered);
        LocalDate today = Times.today(clock);
        Map<String, List<Map<String, Object>>> groups = new LinkedHashMap<>();
        groups.put("today", new ArrayList<>());
        groups.put("yesterday", new ArrayList<>());
        groups.put("earlier", new ArrayList<>());
        for (Notification n : slice) {
            LocalDate d = Times.date(n.getCreatedAt());
            String g = d.equals(today) ? "today" : d.equals(today.minusDays(1)) ? "yesterday" : "earlier";
            groups.get(g).add(view(n));
        }
        Map<String, String> labels = Map.of("today", "Hôm nay", "yesterday", "Hôm qua", "earlier", "Trước đó");
        List<Map<String, Object>> data = new ArrayList<>();
        groups.forEach((g, items) -> {
            if (!items.isEmpty()) {
                Map<String, Object> grp = new LinkedHashMap<>();
                grp.put("group", g);
                grp.put("label", labels.get(g));
                grp.put("items", items);
                data.add(grp);
            }
        });
        Map<String, Object> meta = PageMeta.meta(req, filtered.size());
        meta.put("totalAll", all.size());
        meta.put("unreadCount", all.stream().filter(n -> n.getReadAt() == null).count());
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("all", all.size());
        for (String t : TYPES) {
            counts.put(t, all.stream().filter(n -> t.equals(n.getType())).count());
        }
        meta.put("countsByType", counts);
        Instant weekStart = Times.startOf(today.with(DayOfWeek.MONDAY));
        Map<String, Object> week = new LinkedHashMap<>();
        for (String t : TYPES) {
            week.put(t, all.stream().filter(n -> t.equals(n.getType()) && !n.getCreatedAt().isBefore(weekStart)).count());
        }
        meta.put("thisWeek", week);
        return Map.of("data", data, "meta", meta);
    }

    public long unreadCount(String userId) {
        return repo.countByUserIdAndReadAtIsNull(userId);
    }

    // ---------- NOTI-03 ----------
    @Transactional
    public Map<String, Object> markRead(String userId, String id) {
        Notification n = repo.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
        if (n.getReadAt() == null) {
            n.setReadAt(clock.instant());
            repo.flush();
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", n.getId());
        m.put("read", true);
        m.put("readAt", n.getReadAt());
        m.put("unreadCount", repo.countByUserIdAndReadAtIsNull(userId));
        return m;
    }

    // ---------- NOTI-04 ----------
    @Transactional
    public Map<String, Object> markAllRead(String userId, String type) {
        String t = type == null || type.isBlank() ? null : type;
        int updated = repo.markAllRead(userId, t, clock.instant());
        return Map.of("updated", updated, "unreadCount", repo.countByUserIdAndReadAtIsNull(userId));
    }
}
