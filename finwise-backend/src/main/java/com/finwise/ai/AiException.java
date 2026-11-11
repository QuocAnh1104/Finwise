package com.finwise.ai;

import com.finwise.common.ApiException;
import com.finwise.common.ErrorCode;

/**
 * Lỗi khi gọi nhà cung cấp AI. Ánh xạ sang {@code 502 LLM_UNAVAILABLE} (API_CONTRACT §3).
 * NOT_CONFIGURED: thiếu API key / model; PROVIDER_ERROR: lỗi tạm thời (5xx, quá hạn, phản hồi rỗng).
 */
public class AiException extends RuntimeException {

    public enum Kind { NOT_CONFIGURED, PROVIDER_ERROR }

    private final Kind kind;

    public AiException(Kind kind) {
        this(kind, null);
    }

    public AiException(Kind kind, String message) {
        super(message == null ? kind.name() : message, null, false, false);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }

    public ApiException toApi() {
        return new ApiException(ErrorCode.LLM_UNAVAILABLE, kind == Kind.NOT_CONFIGURED
                ? com.finwise.common.Lang.t("Trợ lý AI chưa được cấu hình (thiếu API key)", "AI assistant is not configured")
                : null);
    }
}
