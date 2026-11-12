package com.finwise.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Arrays;
import java.util.List;

/** Cấu hình ứng dụng (tiền tố {@code app.*}); phần AI ở {@link AiProperties}. */
@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String frontendUrl = "http://localhost:5173";
    private String corsOrigins = "http://localhost:5173";
    private String publicBaseUrl = "http://localhost:8080";
    private String storageDir = "./storage";
    private Jwt jwt = new Jwt();
    private Mail mail = new Mail();
    private Admin admin = new Admin();
    private Seed seed = new Seed();
    private Plaid plaid = new Plaid();

    public List<String> corsOriginList() {
        return Arrays.stream(corsOrigins.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    @Getter
    @Setter
    public static class Jwt {
        private String secret = "";
        private int accessTtlMinutes = 15;
        private int refreshTtlDays = 7;
        private int refreshRememberTtlDays = 30;
        private boolean cookieSecure = true;
    }

    @Getter
    @Setter
    public static class Mail {
        private String from = "Finwise <no-reply@finwise.app>";
    }

    @Getter
    @Setter
    public static class Admin {
        private String email = "admin@finwise.app";
        private String password = "";
    }

    @Getter
    @Setter
    public static class Seed {
        private boolean demo = false;
        /** Kho tri thức RAG mẫu (nội dung hệ thống, không phải dữ liệu người dùng) — mặc định luôn tạo khi kho trống. */
        private boolean knowledge = true;
    }

    @Getter
    @Setter
    public static class Plaid {
        private String env = "mock";
        private String clientId = "";
        private String secret = "";
        private String webhookUrl = "";
        private String countryCodes = "US";
        private String tokenKey = "";
        private long usdToVndRate = 25000;
        private boolean verifyWebhook = true;

        public boolean mock() {
            return "mock".equalsIgnoreCase(env) || clientId == null || clientId.isBlank();
        }

        public String baseUrl() {
            return switch (env.toLowerCase()) {
                case "production" -> "https://production.plaid.com";
                case "development" -> "https://development.plaid.com";
                default -> "https://sandbox.plaid.com";
            };
        }
    }
}
