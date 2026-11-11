package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** Một Item Plaid (một ngân hàng, có thể gồm nhiều tài khoản). access_token chỉ lưu dạng mã hóa AES-256-GCM. */
@Getter
@Setter
@Entity
@Table(name = "bank_connections")
public class BankConnection extends UuidEntity {

    private String userId;
    private String plaidItemId;
    private String accessTokenEnc;
    private String institutionId;
    private String institutionName;
    private String institutionLogoUrl;
    /** healthy | login_required | error | disconnected */
    private String status;
    /** syncing | synced | login_required | error */
    private String syncStatus;
    private String syncPhase;
    private int syncPercent;
    private String syncCursor;
    private int importedTransactions;
    private int initialSyncDays = 90;
    private String products;
    private String lastError;
    private Instant lastSyncedAt;
    private Instant createdAt;
    private Instant disconnectedAt;

    public boolean disconnected() {
        return "disconnected".equals(status);
    }
}
