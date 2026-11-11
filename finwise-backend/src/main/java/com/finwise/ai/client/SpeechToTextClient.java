package com.finwise.ai.client;

/** Chuyển giọng nói thành văn bản ở server (F06, CHAT-08). (Lấy từ repo AI.) */
public interface SpeechToTextClient {

    /** @param audio nội dung ghi âm; không được lưu lại sau khi chuyển */
    String transcribe(byte[] audio, String filename, String language);

    boolean sttAvailable();
}
