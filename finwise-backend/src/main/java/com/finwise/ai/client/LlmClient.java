package com.finwise.ai.client;

import java.util.List;
import java.util.function.Consumer;

/**
 * Gọi mô hình ngôn ngữ. Cài đặt mặc định: {@link OpenAiCompatibleClient}; test dùng bản giả lập. (Lấy từ repo AI.)
 */
public interface LlmClient {

    String chat(String model, List<ChatMessage> messages, double temperature);

    /** Như {@link #chat} nhưng đẩy từng đoạn chữ cho {@code onDelta} ngay khi nhà cung cấp gửi về (SSE). */
    default String stream(String model, List<ChatMessage> messages, double temperature, Consumer<String> onDelta) {
        String text = chat(model, messages, temperature);
        onDelta.accept(text);
        return text;
    }

    /** Có đủ cấu hình (URL + key) để gọi hay không. */
    boolean available();
}
