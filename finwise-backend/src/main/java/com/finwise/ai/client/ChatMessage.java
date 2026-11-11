package com.finwise.ai.client;

/**
 * Một tin nhắn gửi cho LLM theo định dạng OpenAI: role = system | user | assistant. (Lấy từ repo AI.)
 */
public record ChatMessage(String role, String content) {

    public static ChatMessage system(String content) {
        return new ChatMessage("system", content);
    }

    public static ChatMessage user(String content) {
        return new ChatMessage("user", content);
    }

    public static ChatMessage assistant(String content) {
        return new ChatMessage("assistant", content);
    }
}
