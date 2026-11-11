package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** Token một lần cho xác thực email (VERIFY_EMAIL, 24 giờ) và đặt lại mật khẩu (RESET_PASSWORD, 30 phút). */
@Getter
@Setter
@Entity
@Table(name = "email_tokens")
public class EmailToken extends UuidEntity {

    public static final String VERIFY = "VERIFY_EMAIL";
    public static final String RESET = "RESET_PASSWORD";

    private String userId;
    private String purpose;
    private String tokenHash;
    private Instant expiresAt;
    private Instant usedAt;
    private Instant createdAt;
}
