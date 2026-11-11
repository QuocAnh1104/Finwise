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
@Table(name = "recurring_streams")
public class RecurringStream extends UuidEntity {

    private String userId;
    private String merchantName;
    private String merchantKey;
    private String categoryId;
    /** weekly | biweekly | monthly | yearly */
    private String frequency;
    private long averageAmount;
    private LocalDate lastDate;
    private LocalDate nextExpectedDate;
    /** active | ended */
    private String status;
    private boolean autoDetected = true;
    private String externalStreamId;
    private Instant updatedAt;
}
