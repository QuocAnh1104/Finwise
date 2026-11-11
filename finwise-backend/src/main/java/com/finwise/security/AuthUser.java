package com.finwise.security;

/** Người dùng đã xác thực của request hiện tại (lấy từ access token). */
public record AuthUser(String id, String role, String sessionId) {

    public boolean admin() {
        return "admin".equals(role);
    }
}
