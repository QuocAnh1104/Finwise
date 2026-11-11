package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "accounts")
public class Account extends UuidEntity {

    private String userId;
    private String connectionId;
    private String plaidAccountId;
    private String institutionName;
    private String name;
    private String mask;
    /** depository | credit | loan | investment | other */
    private String type;
    /** checking | savings | credit_card | student | mortgage | other */
    private String subtype;
    private long currentBalance;
    private Long availableBalance;
    private Long creditLimit;
    private String currency = "VND";
    /** active | disconnected */
    private String status = "active";
    private boolean lowBalanceAlerted;
    private Instant lastSyncedAt;
    private Instant createdAt;

    public String label() {
        return institutionName + (mask == null ? "" : " ****" + mask);
    }

    /** Tài khoản dùng để chi tiêu hằng ngày; khoản vay / đầu tư được theo dõi ở Quản lý nợ, không tính vào thu chi. */
    public boolean spending() {
        return "depository".equals(type) || "credit".equals(type);
    }

    public boolean active() {
        return "active".equals(status);
    }
}
