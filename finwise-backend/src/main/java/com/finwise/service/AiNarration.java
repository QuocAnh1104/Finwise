package com.finwise.service;

import java.util.Map;
import java.util.Optional;

/**
 * Dùng LLM để DIỄN ĐẠT số liệu do code tính (không để LLM tự tính số). Lỗi hay chưa cấu hình AI thì trả rỗng
 * để API vẫn trả số liệu (ví dụ DEBT-09 {@code aiAdvice=null}). Cài đặt ở {@code com.finwise.ai.Narrator}.
 */
public interface AiNarration {

    /** Lời khuyên cho kết quả so sánh Snowball / Avalanche (kèm nguồn RAG nếu có): {text, sources}. */
    Optional<Map<String, Object>> debtStrategyAdvice(Map<String, Object> comparison);

    /** Nhận định ngắn (1–2 câu) từ dữ liệu JSON theo chỉ dẫn. */
    Optional<String> insight(String instruction, Object data);
}
