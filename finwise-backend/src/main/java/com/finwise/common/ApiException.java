package com.finwise.common;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lỗi nghiệp vụ trả về theo định dạng {@code {"error": {...}}} (API_CONTRACT §1, §3). */
public class ApiException extends RuntimeException {

    private final ErrorCode code;
    private final List<Map<String, Object>> details;
    private final Map<String, String> headers = new LinkedHashMap<>();

    public ApiException(ErrorCode code) {
        this(code, null, null);
    }

    public ApiException(ErrorCode code, String message) {
        this(code, message, null);
    }

    public ApiException(ErrorCode code, String message, List<Map<String, Object>> details) {
        super(message == null ? code.message() : message, null, false, false);
        this.code = code;
        this.details = details;
    }

    public static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND);
    }

    /** Lỗi theo một trường, ví dụ ("monthlyPayment", "PAYMENT_TOO_LOW", "…"). */
    public static ApiException field(String field, String detailCode, String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, null,
                List.of(Checks.detail(field, detailCode, message)));
    }

    public static ApiException rateLimited(long retryAfterSeconds) {
        ApiException e = new ApiException(ErrorCode.RATE_LIMITED, null,
                List.of(new LinkedHashMap<>(Map.of("retryAfter", Math.max(1, retryAfterSeconds)))));
        e.header("Retry-After", String.valueOf(Math.max(1, retryAfterSeconds)));
        return e;
    }

    public ApiException header(String name, String value) {
        headers.put(name, value);
        return this;
    }

    public ErrorCode code() {
        return code;
    }

    public List<Map<String, Object>> details() {
        return details;
    }

    public Map<String, String> headers() {
        return headers;
    }
}
