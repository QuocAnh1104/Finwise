package com.finwise.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

@Getter
@Setter
@Entity
@Table(name = "debt_payments")
public class DebtPayment extends UuidEntity {

    private String debtId;
    private String userId;
    @Column(name = "payment_date")
    private LocalDate date;
    private long amount;
    private long principalPart;
    private long interestPart;
    private long balanceAfter;
    private String note;
    private String source = "manual";
    private Instant createdAt;
}
