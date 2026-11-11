package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "sync_jobs")
public class SyncJob extends UuidEntity {

    private String userId;
    private String connectionId;
    /** running | done | failed */
    private String status;
    private String error;
    private Instant startedAt;
    private Instant finishedAt;
}
