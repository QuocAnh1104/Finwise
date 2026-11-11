package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * Phiên đăng nhập gắn với refresh token (lưu băm). Refresh xoay vòng: token cũ được giữ ở
 * {@code previousTokenHash}; dùng lại token cũ → thu hồi cả phiên (phát hiện đánh cắp token).
 */
@Getter
@Setter
@Entity
@Table(name = "sessions")
public class UserSession extends UuidEntity {

    private String userId;
    private String refreshTokenHash;
    private String previousTokenHash;
    private String device;
    private String browser;
    private String ip;
    private String location;
    private boolean rememberMe;
    private Instant createdAt;
    private Instant lastActiveAt;
    private Instant expiresAt;
    private Instant revokedAt;

    public boolean active(Instant now) {
        return revokedAt == null && expiresAt.isAfter(now);
    }
}
