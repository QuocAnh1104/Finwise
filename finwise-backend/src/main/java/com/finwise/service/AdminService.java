package com.finwise.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finwise.common.ApiException;
import com.finwise.common.ApiMetrics;
import com.finwise.common.Checks;
import com.finwise.common.Csv;
import com.finwise.common.ErrorCode;
import com.finwise.common.Lang;
import com.finwise.common.Money;
import com.finwise.common.PageMeta;
import com.finwise.common.Text;
import com.finwise.common.Times;
import com.finwise.entity.Account;
import com.finwise.entity.AuditLog;
import com.finwise.entity.BankConnection;
import com.finwise.entity.Message;
import com.finwise.entity.User;
import com.finwise.repo.AccountRepo;
import com.finwise.repo.AuditLogRepo;
import com.finwise.repo.BankConnectionRepo;
import com.finwise.repo.ConversationRepo;
import com.finwise.repo.MessageRepo;
import com.finwise.repo.UserRepo;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** M8 — AdminStatsService, AdminUserService, LogQueryService (ADM-01 … ADM-09, ADM-22, ADM-23). */
@Service
public class AdminService {

    private final UserRepo users;
    private final AccountRepo accounts;
    private final BankConnectionRepo connections;
    private final ConversationRepo conversations;
    private final MessageRepo messages;
    private final AuditLogRepo logs;
    private final SessionService sessions;
    private final HealthService health;
    private final ApiMetrics metrics;
    private final AuditService audit;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;

    public AdminService(UserRepo users, AccountRepo accounts, BankConnectionRepo connections, ConversationRepo conversations,
                        MessageRepo messages, AuditLogRepo logs, SessionService sessions, HealthService health, ApiMetrics metrics,
                        AuditService audit, JdbcTemplate jdbc, ObjectMapper mapper, Clock clock) {
        this.users = users;
        this.accounts = accounts;
        this.connections = connections;
        this.conversations = conversations;
        this.messages = messages;
        this.logs = logs;
        this.sessions = sessions;
        this.health = health;
        this.metrics = metrics;
        this.audit = audit;
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
    }

    private static Map<String, Object> metric(long value, Double change) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("value", value);
        m.put("changePercent", change != null ? change : value == 0 ? 0.0 : 100.0);
        return m;
    }

    // ---------- ADM-01 ----------
    public Map<String, Object> overview(String range) {
        int days = "30d".equals(range) ? 30 : 7;
        Instant now = clock.instant();
        Instant start = now.minusSeconds(days * 86400L);
        long totalUsers = users.countByRole("user");
        long usersBefore = users.countByRoleAndCreatedAtBefore("user", start);
        LocalDate today = Times.today(clock);
        long activeToday = count("select count(*) from user_activity_days a join users u on u.id = a.user_id where u.role = 'user' and a.activity_date = ?", today);
        long activeYesterday = count("select count(*) from user_activity_days a join users u on u.id = a.user_id where u.role = 'user' and a.activity_date = ?", today.minusDays(1));
        long convs = conversations.count();
        long convsBefore = conversations.countByCreatedAtBefore(start);
        long acc = accounts.countAllActive();
        long accBefore = accounts.countActiveCreatedBefore(start);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("range", days + "d");
        out.put("totalUsers", metric(totalUsers, Money.changePct(totalUsers, usersBefore)));
        out.put("activeToday", metric(activeToday, Money.changePct(activeToday, activeYesterday)));
        out.put("aiConversations", metric(convs, Money.changePct(convs, convsBefore)));
        out.put("connectedBankAccounts", metric(acc, Money.changePct(acc, accBefore)));
        return out;
    }

    private long count(String sql, Object... args) {
        Long v = jdbc.queryForObject(sql, Long.class, args);
        return v == null ? 0 : v;
    }

    // ---------- ADM-02 ----------
    public Map<String, Object> newUsers(String granularity, Integer limit) {
        String g = granularity == null ? "day" : granularity;
        if (!List.of("day", "week", "month").contains(g)) {
            throw ApiException.field("granularity", "OUT_OF_RANGE", Lang.t("granularity phải là day, week hoặc month", "invalid granularity"));
        }
        int n = limit == null ? 14 : Math.max(1, Math.min(limit, 90));
        LocalDate today = Times.today(clock);
        List<LocalDate> starts = new ArrayList<>();
        for (int i = n - 1; i >= 0; i--) {
            starts.add(switch (g) {
                case "week" -> today.with(DayOfWeek.MONDAY).minusWeeks(i);
                case "month" -> YearMonth.from(today).minusMonths(i).atDay(1);
                default -> today.minusDays(i);
            });
        }
        List<Instant> created = users.createdSince(Times.startOf(starts.get(0)));
        List<Map<String, Object>> points = new ArrayList<>();
        for (int i = 0; i < starts.size(); i++) {
            LocalDate from = starts.get(i);
            LocalDate to = i + 1 < starts.size() ? starts.get(i + 1) : today.plusDays(1);
            long c = created.stream().filter(t -> !Times.date(t).isBefore(from) && Times.date(t).isBefore(to)).count();
            points.add(Map.of("from", from.toString(), "count", c));
        }
        return Map.of("granularity", g, "points", points);
    }

    // ---------- ADM-03 ----------
    public Map<String, Object> conversationStats(Integer daysParam) {
        int days = daysParam == null ? 7 : Math.max(1, Math.min(daysParam, 90));
        LocalDate today = Times.today(clock);
        LocalDate from = today.minusDays(days - 1L);
        Map<LocalDate, Set<String>> perDay = new LinkedHashMap<>();
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            perDay.put(d, new HashSet<>());
        }
        for (Object[] row : messages.userMessageTimesSince(Times.startOf(from))) {
            LocalDate d = Times.date((Instant) row[1]);
            perDay.computeIfAbsent(d, k -> new HashSet<>()).add((String) row[0]);
        }
        List<Map<String, Object>> points = new ArrayList<>();
        perDay.forEach((d, s) -> points.add(Map.of("date", d.toString(), "count", s.size())));
        long up = 0;
        long down = 0;
        for (Object[] row : messages.feedbackCounts(Times.startOf(from))) {
            if ("up".equals(row[0])) {
                up = ((Number) row[1]).longValue();
            } else if ("down".equals(row[0])) {
                down = ((Number) row[1]).longValue();
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("points", points);
        out.put("positiveFeedbackPercent", up + down == 0 ? null : Money.pct(up, up + down));
        out.put("feedbackCount", up + down);
        return out;
    }

    // ---------- ADM-04 ----------
    public List<Map<String, Object>> topQuestions(Integer limit, Integer daysParam) {
        int n = limit == null ? 5 : limit == 10 ? 10 : 5;
        int days = daysParam == null ? 30 : Math.max(1, Math.min(daysParam, 365));
        List<Message> list = messages.userMessagesSince(clock.instant().minusSeconds(days * 86400L));
        // Gộp câu giống nhau: chuẩn hóa (bỏ dấu, dấu câu) rồi gộp theo độ trùng từ (Jaccard ≥ 0,7). Không trả người hỏi.
        List<String> keys = new ArrayList<>();
        List<Set<String>> tokens = new ArrayList<>();
        List<String> representative = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        for (Message m : list) {
            String norm = Text.fold(m.getContent()).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
            if (norm.isEmpty()) {
                continue;
            }
            Set<String> t = new HashSet<>(List.of(norm.split(" ")));
            int match = -1;
            for (int i = 0; i < keys.size(); i++) {
                if (keys.get(i).equals(norm) || jaccard(tokens.get(i), t) >= 0.7) {
                    match = i;
                    break;
                }
            }
            if (match < 0) {
                keys.add(norm);
                tokens.add(t);
                representative.add(Text.truncate(m.getContent().trim(), 200));
                counts.add(1);
            } else {
                counts.set(match, counts.get(match) + 1);
            }
        }
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < keys.size(); i++) {
            idx.add(i);
        }
        idx.sort((a, b) -> counts.get(b) - counts.get(a));
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i : idx.subList(0, Math.min(n, idx.size()))) {
            out.add(Map.of("question", representative.get(i), "count", counts.get(i)));
        }
        return out;
    }

    private static double jaccard(Set<String> a, Set<String> b) {
        Set<String> inter = new HashSet<>(a);
        inter.retainAll(b);
        Set<String> union = new HashSet<>(a);
        union.addAll(b);
        return union.isEmpty() ? 0 : inter.size() / (double) union.size();
    }

    // ---------- ADM-05 ----------
    public Map<String, Object> systemHealth() {
        ApiMetrics.Snapshot s = metrics.snapshot();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("api", Map.of("p50Ms", s.p50(), "p95Ms", s.p95(), "requests", s.count()));
        out.put("errorRatePercent", s.errorRatePercent());
        out.put("uptimePercent", s.uptimePercent());
        out.put("windowHours", 24);
        out.put("startedAt", metrics.startedAt());
        out.put("dependencies", health.checks());
        return out;
    }

    // ---------- ADM-06 ----------
    Specification<User> userSpec(String q, String status, String from, String to) {
        LocalDate f = Times.parseDate("registeredFrom", from);
        LocalDate t = Times.parseDate("registeredTo", to);
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("role"), "user"));
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase() + "%";
                p.add(cb.or(cb.like(cb.lower(root.get("fullName")), like), cb.like(cb.lower(root.get("email")), like)));
            }
            if (status != null && !status.isBlank() && !"all".equals(status)) {
                p.add(cb.equal(root.get("status"), status));
            }
            if (f != null) {
                p.add(cb.greaterThanOrEqualTo(root.get("createdAt"), Times.startOf(f)));
            }
            if (t != null) {
                p.add(cb.lessThan(root.get("createdAt"), Times.startOf(t.plusDays(1))));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
    }

    private Sort userSort(String sort) {
        String s = sort == null || sort.isBlank() ? "createdAt:desc" : sort;
        String[] parts = s.split(":");
        String field = switch (parts[0]) {
            case "fullName", "email", "createdAt", "status", "lastActiveAt" -> parts[0];
            default -> throw ApiException.field("sort", "OUT_OF_RANGE", Lang.t("Trường sắp xếp không hỗ trợ", "Unsupported sort field"));
        };
        return parts.length > 1 && "asc".equalsIgnoreCase(parts[1]) ? Sort.by(field).ascending() : Sort.by(field).descending();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> users(String q, String status, String from, String to, String sort, Integer page, Integer pageSize) {
        PageMeta.Req req = PageMeta.req(page, pageSize, 20);
        Page<User> p = users.findAll(userSpec(q, status, from, to), PageRequest.of(req.page() - 1, req.pageSize(), userSort(sort)));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (User u : p.getContent()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", u.getId());
            m.put("fullName", u.getFullName());
            m.put("email", u.getEmail());
            m.put("createdAt", u.getCreatedAt());
            m.put("lastActiveAt", u.getLastActiveAt());
            m.put("bankAccountCount", accounts.countActive(u.getId()));
            m.put("status", u.getStatus());
            rows.add(m);
        }
        return Map.of("data", rows, "meta", PageMeta.meta(req, p.getTotalElements()));
    }

    // ---------- ADM-07 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> user(String id) {
        User u = users.findById(id).orElseThrow(ApiException::notFound);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("fullName", u.getFullName());
        m.put("email", u.getEmail());
        m.put("phone", u.getPhone());
        m.put("role", u.getRole());
        m.put("status", u.getStatus());
        m.put("statusReason", u.getStatusReason());
        m.put("emailVerified", u.isEmailVerified());
        m.put("twoFactorEnabled", u.isTwoFactorEnabled());
        m.put("createdAt", u.getCreatedAt());
        m.put("lastActiveAt", u.getLastActiveAt());
        List<Map<String, Object>> banks = new ArrayList<>();
        for (BankConnection c : connections.findByUserIdOrderByCreatedAt(u.getId())) {
            for (Account a : accounts.findByConnectionId(c.getId())) {
                Map<String, Object> b = new LinkedHashMap<>();
                b.put("institutionName", c.getInstitutionName());
                b.put("mask", a.getMask());
                b.put("status", c.getStatus());
                banks.add(b);
            }
        }
        // Không trả số dư, giao dịch hay nội dung hội thoại (quyền riêng tư)
        m.put("bankConnections", banks);
        m.put("conversationCount", count("select count(*) from conversations where user_id = ?", u.getId()));
        return m;
    }

    // ---------- ADM-08 ----------
    @Transactional
    public Map<String, Object> setStatus(String adminId, String id, Map<String, Object> raw) {
        User u = users.findById(id).orElseThrow(ApiException::notFound);
        if (u.getId().equals(adminId) || u.isAdmin()) {
            throw new ApiException(ErrorCode.FORBIDDEN, Lang.t("Không thể đổi trạng thái của chính mình hoặc của quản trị viên khác",
                    "Cannot change your own or another admin's status"));
        }
        String status = raw.get("status") == null ? null : raw.get("status").toString();
        String reason = raw.get("reason") == null ? null : raw.get("reason").toString().trim();
        Checks c = new Checks();
        if (c.required("status", status) && !List.of("active", "inactive", "locked").contains(status)) {
            c.outOfRange("status", "status phải là active, inactive hoặc locked", "invalid status");
        }
        if ("locked".equals(status) && (reason == null || reason.isBlank())) {
            c.required("reason", null);
        }
        c.maxLength("reason", reason, 500);
        c.throwIfAny();
        String old = u.getStatus();
        u.setStatus(status);
        u.setStatusReason(reason);
        u.setUpdatedAt(clock.instant());
        if (!"active".equals(status)) {
            sessions.revokeAll(u.getId());
        } else {
            u.setLockedUntil(null);
        }
        audit.info(adminId, "admin.user_status", "Đổi trạng thái " + u.getEmail() + ": " + old + " → " + status,
                Map.of("targetUserId", u.getId(), "reason", reason == null ? "" : reason));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("status", u.getStatus());
        m.put("updatedAt", u.getUpdatedAt());
        return m;
    }

    // ---------- ADM-09 ----------
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> exportUsers(String q, String status, String from, String to, String sort) {
        List<User> list = users.findAll(userSpec(q, status, from, to), userSort(sort));
        Csv csv = new Csv().row("Họ tên", "Email", "Ngày đăng ký", "Số tài khoản ngân hàng", "Trạng thái");
        for (User u : list) {
            csv.row(u.getFullName(), u.getEmail(), Times.vnDate(Times.date(u.getCreatedAt())), accounts.countActive(u.getId()), u.getStatus());
        }
        return csv.response("finwise-users-" + Times.today(clock) + ".csv");
    }

    // ---------- ADM-22 ----------
    Specification<AuditLog> logSpec(String event, String userId, String from, String to, String level) {
        Instant f = Times.parseInstant("from", from);
        Instant t = Times.parseInstant("to", to);
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            if (event != null && !event.isBlank()) {
                p.add(event.endsWith(".*") ? cb.like(root.get("event"), event.substring(0, event.length() - 1) + "%")
                        : cb.equal(root.get("event"), event));
            }
            if (userId != null && !userId.isBlank()) {
                p.add(cb.equal(root.get("userId"), userId));
            }
            if (f != null) {
                p.add(cb.greaterThanOrEqualTo(root.get("createdAt"), f));
            }
            if (t != null) {
                p.add(cb.lessThanOrEqualTo(root.get("createdAt"), t));
            }
            if (level != null && !level.isBlank() && !"all".equals(level)) {
                p.add(cb.equal(root.get("level"), level));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
    }

    @Transactional(readOnly = true)
    public Map<String, Object> logs(String event, String userId, String from, String to, String level, Integer page, Integer pageSize) {
        PageMeta.Req req = PageMeta.req(page, pageSize, 50);
        Page<AuditLog> p = logs.findAll(logSpec(event, userId, from, to, level),
                PageRequest.of(req.page() - 1, req.pageSize(), Sort.by("createdAt").descending()));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (AuditLog a : p.getContent()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.getId());
            m.put("timestamp", a.getCreatedAt());
            if (a.getUserId() != null || a.getUserEmail() != null) {
                Map<String, Object> u = new LinkedHashMap<>();
                u.put("id", a.getUserId());
                u.put("fullName", a.getUserName());
                u.put("email", a.getUserEmail());
                m.put("user", u);
            } else {
                m.put("user", null);
            }
            m.put("event", a.getEvent());
            m.put("description", a.getDescription());
            m.put("ip", a.getIp());
            m.put("level", a.getLevel());
            m.put("detail", parse(a.getDetailJson()));
            rows.add(m);
        }
        return Map.of("data", rows, "meta", PageMeta.meta(req, p.getTotalElements()));
    }

    private Object parse(String json) {
        if (json == null) {
            return null;
        }
        try {
            return mapper.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- ADM-23 ----------
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> exportLogs(String event, String userId, String from, String to, String level) {
        Page<AuditLog> p = logs.findAll(logSpec(event, userId, from, to, level), PageRequest.of(0, 100_000, Sort.by("createdAt").descending()));
        Csv csv = new Csv().row("Thời gian", "Người dùng", "Sự kiện", "Mô tả", "IP", "Mức độ");
        for (AuditLog a : p.getContent()) {
            csv.row(Times.vn(a.getCreatedAt()).toString(), a.getUserEmail(), a.getEvent(), a.getDescription(), a.getIp(), a.getLevel());
        }
        return csv.response("finwise-logs-" + Times.today(clock) + ".csv");
    }

    @SuppressWarnings("unused")
    private static Date sql(LocalDate d) {
        return Date.valueOf(d);
    }
}
