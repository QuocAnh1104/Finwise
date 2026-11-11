package com.finwise.service;

import com.finwise.common.Times;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ghi lần hoạt động cuối của phiên / người dùng và ngày hoạt động (thống kê ADM-01) — tối đa 1 lần ghi / 5 phút / phiên.
 */
@Slf4j
@Service
public class ActivityTracker {

    private static final long THROTTLE_MS = 5 * 60_000;

    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final Map<String, Long> lastWrite = new ConcurrentHashMap<>();

    public ActivityTracker(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void touch(String userId, String sessionId) {
        long now = clock.millis();
        Long last = lastWrite.get(sessionId);
        if (last != null && now - last < THROTTLE_MS) {
            return;
        }
        lastWrite.put(sessionId, now);
        if (lastWrite.size() > 100_000) {
            lastWrite.clear();
        }
        try {
            Timestamp ts = Timestamp.from(Instant.ofEpochMilli(now));
            jdbc.update("update sessions set last_active_at = ? where id = ?", ts, sessionId);
            jdbc.update("update users set last_active_at = ? where id = ?", ts, userId);
            markDay(userId, Times.today(clock));
        } catch (Exception e) {
            log.debug("Không ghi được hoạt động: {}", e.getMessage());
        }
    }

    public void markDay(String userId, LocalDate day) {
        Integer exists = jdbc.queryForObject(
                "select count(*) from user_activity_days where user_id = ? and activity_date = ?", Integer.class, userId, day);
        if (exists == null || exists == 0) {
            jdbc.update("insert into user_activity_days (user_id, activity_date) values (?, ?)", userId, day);
        }
    }
}
