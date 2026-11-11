package com.finwise.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Arrays;
import java.util.List;

/**
 * Kết nối tới nhà cung cấp AI tương thích OpenAI API (mặc định Vilao AI) — lấy từ repo AI
 * (fintech-chatbot/config/properties/AiProperties). Mỗi năng lực (chat, embedding, giọng nói) cấu hình riêng.
 * {@code hedgeAfterMs} + {@code fallbackModel}: model chính chưa trả lời sau {@code hedgeAfterMs} thì gửi thêm yêu cầu
 * tới model dự phòng, lấy kết quả về trước; 0 = tắt.
 */
@ConfigurationProperties(prefix = "app.ai")
public record AiProperties(int timeoutSeconds, int hedgeAfterMs, String fallbackModel, String availableModels,
                           Endpoint chat, Endpoint embedding, Endpoint stt, Tasks tasks) {

    public boolean hasFallbackModel() {
        return fallbackModel != null && !fallbackModel.isBlank();
    }

    public List<String> availableModelList() {
        if (availableModels == null || availableModels.isBlank()) {
            return List.of(chat.model());
        }
        return Arrays.stream(availableModels.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    public record Endpoint(String baseUrl, String apiKey, String model) {

        public boolean hasKey() {
            return apiKey != null && !apiKey.isBlank();
        }

        public boolean hasModel() {
            return model != null && !model.isBlank();
        }

        /** Server chạy trên máy (localhost) không cần API key. */
        public boolean isLocal() {
            return baseUrl != null && (baseUrl.contains("localhost") || baseUrl.contains("127.0.0.1"));
        }

        public boolean usable() {
            return baseUrl != null && !baseUrl.isBlank() && (hasKey() || isLocal());
        }
    }

    public record Tasks(String router, String extraction, String answer, String advice, String judge) {
    }
}
