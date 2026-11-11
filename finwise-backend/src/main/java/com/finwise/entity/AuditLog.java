package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "audit_logs")
public class AuditLog extends UuidEntity {

    private Instant createdAt;
    private String userId;
    private String userName;
    private String userEmail;
    private String event;
    private String description;
    private String ip;
    /** info | warning | error */
    private String level;
    private String detailJson;
}
