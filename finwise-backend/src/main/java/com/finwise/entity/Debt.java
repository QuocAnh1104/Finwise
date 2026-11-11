package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;

/** Khoản nợ: nguồn manual (Màn 15) hoặc plaid (/liabilities/get). remaining = principal − paidAmount. */
@Getter
@Setter
@Entity
@Table(name = "debts")
public class Debt extends UuidEntity {

    private String userId;
    private String name;
    /** credit_card | personal_loan | student_loan | mortgage | car_loan | other */
    private String type;
    private String lender;
    /** manual | plaid */
    private String source;
    private String externalId;
    private long principal;
    private long paidAmount;
    private double interestRate;
    private LocalDate startDate;
    private Integer termMonths;
    private Long monthlyPayment;
    private Integer paymentDay;
    /** Hạn kế tiếp do ngân hàng báo (nợ từ Plaid); null thì tính theo paymentDay. */
    private LocalDate nextDueOverride;
    private String note;
    /** active | paid_off */
    private String status = "active";
    private Instant createdAt;
    private Instant updatedAt;

    public long remaining() {
        return Math.max(0, principal - paidAmount);
    }

    public boolean active() {
        return "active".equals(status);
    }
}
