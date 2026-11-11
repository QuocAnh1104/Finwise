package com.finwise.common;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Phản hồi thành công: {@code {"data": ..., "meta": {...}}}; {@code meta} chỉ có khi cần. */
public record ApiResponse(Object data, @JsonInclude(JsonInclude.Include.NON_NULL) Object meta) {

    public static ApiResponse of(Object data) {
        return new ApiResponse(data, null);
    }

    public static ApiResponse of(Object data, Object meta) {
        return new ApiResponse(data, meta);
    }
}
