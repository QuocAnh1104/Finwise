package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** Thử thách 2FA: LOGIN (mfaToken sống 5 phút) hoặc ENABLE (bật 2FA bằng email). */
@Getter
@Setter
@Entity
@Table(name = "mfa_challenges")
public class MfaChallenge extends UuidEntity {

    public static final String LOGIN = "LOGIN";
    public static final String ENABLE = "ENABLE";

    private String userId;
    private String purpose;
    private String tokenHash;
    private String method;
    private String codeHash;
    private Instant codeExpiresAt;
    private int attempts;
    private Instant lastSentAt;
    private boolean rememberMe;
    private Instant expiresAt;
    private Instant usedAt;
    private Instant createdAt;
}
