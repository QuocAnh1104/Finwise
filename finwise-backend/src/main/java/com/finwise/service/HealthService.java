package com.finwise.service;

import com.finwise.ai.client.EmbeddingClient;
import com.finwise.ai.client.LlmClient;
import com.finwise.common.ApiMetrics;
import com.finwise.plaid.PlaidClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * SYS-01 / ADM-05: tình trạng các phụ thuộc. Không gọi API trả phí (LLM, Plaid) mỗi lần kiểm tra — chỉ kiểm tra cấu hình;
 * CSDL kiểm tra thật bằng truy vấn {@code select 1}.
 */
@Service
public class HealthService {

    private final JdbcTemplate jdbc;
    private final LlmClient llm;
    private final EmbeddingClient embeddings;
    private final PlaidClient plaid;
    private final ApiMetrics metrics;

    public HealthService(JdbcTemplate jdbc, LlmClient llm, EmbeddingClient embeddings, PlaidClient plaid, ApiMetrics metrics) {
        this.jdbc = jdbc;
        this.llm = llm;
        this.embeddings = embeddings;
        this.plaid = plaid;
        this.metrics = metrics;
    }

    public boolean databaseOk() {
        try {
            jdbc.queryForObject("select 1", Integer.class);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public Map<String, Object> checks() {
        boolean db = databaseOk();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("database", db ? "ok" : "down");
        m.put("cache", "ok");
        m.put("plaid", plaid.mock() ? "mock" : "ok");
        m.put("llm", llm.available() ? "ok" : "not_configured");
        m.put("vectorStore", db ? (embeddings.embeddingAvailable() ? "ok" : "not_configured") : "down");
        return m;
    }

    /** Lấy mẫu uptime mỗi phút cho ADM-05. */
    @Scheduled(fixedDelay = 60_000, initialDelay = 30_000)
    void sample() {
        metrics.recordHealth(databaseOk());
    }
}
