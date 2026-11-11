package com.finwise.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;

/**
 * Header {@code Idempotency-Key}: gửi lại cùng khóa trong 24 giờ trả lại kết quả cũ, không tạo trùng
 * (DEBT-02, DEBT-06, REP-01).
 */
@Service
public class IdempotencyService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;

    public IdempotencyService(JdbcTemplate jdbc, ObjectMapper mapper, Clock clock) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
    }

    public ResponseEntity<Object> run(String userId, String key, String endpoint, Supplier<ResponseEntity<Object>> action) {
        if (key == null || key.isBlank()) {
            return action.get();
        }
        String k = key.length() > 100 ? key.substring(0, 100) : key;
        Timestamp since = Timestamp.from(clock.instant().minus(Duration.ofHours(24)));
        List<Object[]> rows = jdbc.query(
                "select response_status, response_body from idempotency_keys where user_id = ? and idem_key = ? and endpoint = ? and created_at > ?",
                (rs, i) -> new Object[]{rs.getInt(1), rs.getString(2)}, userId, k, endpoint, since);
        if (!rows.isEmpty()) {
            try {
                JsonNode body = mapper.readTree((String) rows.get(0)[1]);
                return ResponseEntity.status((Integer) rows.get(0)[0]).body(body);
            } catch (Exception e) {
                // bản ghi hỏng → chạy lại
            }
        }
        ResponseEntity<Object> response = action.get();
        try {
            jdbc.update("delete from idempotency_keys where user_id = ? and idem_key = ? and endpoint = ?", userId, k, endpoint);
            jdbc.update("insert into idempotency_keys (user_id, idem_key, endpoint, response_status, response_body, created_at) values (?, ?, ?, ?, ?, ?)",
                    userId, k, endpoint, response.getStatusCode().value(), mapper.writeValueAsString(response.getBody()),
                    Timestamp.from(clock.instant()));
        } catch (Exception ignored) {
            // không lưu được khóa thì vẫn trả kết quả
        }
        return response;
    }

    public void cleanup() {
        jdbc.update("delete from idempotency_keys where created_at < ?", Timestamp.from(clock.instant().minus(Duration.ofHours(24))));
    }
}
