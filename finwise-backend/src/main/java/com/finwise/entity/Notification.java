package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "notifications")
public class Notification extends UuidEntity {

    private String userId;
    /** budget | anomaly | reminder | low_balance */
    private String type;
    /** info | warning | critical */
    private String severity;
    private String title;
    private String body;
    private String targetType;
    private String targetId;
    private String targetRoute;
    private Instant readAt;
    private Instant createdAt;
}
