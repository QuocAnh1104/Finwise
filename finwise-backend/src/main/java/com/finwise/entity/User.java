package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

@Getter
@Setter
@Entity
@Table(name = "users")
public class User extends UuidEntity {

    private String fullName;
    private String email;
    private boolean emailVerified;
    private String passwordHash;
    private String phone;
    private LocalDate dateOfBirth;
    private String gender;
    private String address;
    private String avatarUrl;
    private int avatarVersion;
    private String currency = "VND";
    private String language = "vi";
    /** user | admin */
    private String role = "user";
    /** active | inactive | locked */
    private String status = "active";
    private String statusReason;
    private boolean twoFactorEnabled;
    /** email | totp */
    private String mfaMethod;
    private String totpSecret;
    private String pendingMfaMethod;
    private String pendingTotpSecret;
    private Instant passwordChangedAt;
    private Instant lockedUntil;
    private Instant lastActiveAt;
    private Instant createdAt;
    private Instant updatedAt;

    public boolean isAdmin() {
        return "admin".equals(role);
    }
}
