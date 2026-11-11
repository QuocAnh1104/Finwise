package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "debt_strategy_active")
public class DebtStrategy {

    @Id
    private String userId;
    /** snowball | avalanche */
    private String strategy;
    private long extraMonthly;
    private Instant appliedAt;
}
