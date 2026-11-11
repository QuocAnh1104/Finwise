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
@Table(name = "reports")
public class Report extends UuidEntity {

    private String userId;
    /** pdf | xlsx */
    private String format;
    /** processing | ready | failed */
    private String status;
    private LocalDate fromDate;
    private LocalDate toDate;
    private String sections;
    private String accountIds;
    private String fileName;
    private String storagePath;
    private Long sizeBytes;
    private String errorMessage;
    private Instant createdAt;
    private Instant expiresAt;
}
