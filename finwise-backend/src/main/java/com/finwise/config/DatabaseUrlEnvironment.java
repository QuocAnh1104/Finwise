package com.finwise.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Cho phép cấu hình DB bằng một biến DATABASE_URL dạng postgres://user:pass@host:port/db (định dạng Render/Heroku/Neon).
 * DB_SCHEMA (tùy chọn) = schema riêng của Finwise khi dùng chung database với ứng dụng khác; search_path = schema, public
 * để vẫn thấy extension pgvector nếu nó đã được cài ở public.
 * Chỉ áp dụng khi DATABASE_URL có giá trị và chưa đặt DB_URL.
 */
public class DatabaseUrlEnvironment implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication application) {
        String raw = env.getProperty("DATABASE_URL");
        if (raw == null || raw.isBlank() || env.containsProperty("DB_URL")) {
            return;
        }
        URI uri = URI.create(raw.trim().replaceFirst("^postgres(ql)?://", "http://"));
        String schema = env.getProperty("DB_SCHEMA", "").trim();
        StringBuilder url = new StringBuilder("jdbc:postgresql://").append(uri.getHost());
        if (uri.getPort() > 0) {
            url.append(':').append(uri.getPort());
        }
        url.append(uri.getRawPath());
        String query = uri.getRawQuery();
        if (!schema.isEmpty()) {
            query = (query == null ? "" : query + "&") + "currentSchema=" + schema + ",public";
        }
        if (query != null && !query.isEmpty()) {
            url.append('?').append(query);
        }
        Map<String, Object> props = new HashMap<>();
        props.put("spring.datasource.url", url.toString());
        String userInfo = uri.getRawUserInfo();
        if (userInfo != null) {
            int colon = userInfo.indexOf(':');
            props.put("spring.datasource.username", decode(colon < 0 ? userInfo : userInfo.substring(0, colon)));
            if (colon >= 0) {
                props.put("spring.datasource.password", decode(userInfo.substring(colon + 1)));
            }
        }
        if (!schema.isEmpty()) {
            props.put("spring.flyway.schemas", schema);
            props.put("spring.flyway.default-schema", schema);
            props.put("spring.jpa.properties.hibernate.default_schema", schema);
        }
        env.getPropertySources().addFirst(new MapPropertySource("databaseUrl", props));
    }

    private static String decode(String s) {
        return URLDecoder.decode(s, StandardCharsets.UTF_8);
    }
}
