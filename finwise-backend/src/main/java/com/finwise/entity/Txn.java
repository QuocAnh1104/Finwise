package com.finwise.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

/** Giao dịch. {@code amount} âm = chi, dương = thu (đã đảo dấu so với Plaid). */
@Getter
@Setter
@Entity
@Table(name = "transactions")
public class Txn extends UuidEntity {

    private String userId;
    private String accountId;
    private String externalId;
    private String merchantName;
    private String merchantKey;
    private String description;
    private long amount;
    private String currency = "VND";
    @Column(name = "txn_date")
    private LocalDate date;
    @Column(name = "txn_datetime")
    private Instant datetime;
    /** pending | posted */
    private String status;
    private String categoryId;
    /** plaid | user */
    private String categorySource;
    private String plaidCategory;
    private String note;
    private boolean isRecurring;
    private boolean isTransfer;
    private String searchText;
    private Instant createdAt;
    private Instant updatedAt;
}
