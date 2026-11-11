package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** Cài đặt chung (Màn 25). notifyInApp / notifyEmail là cùng dữ liệu với {@code channels} của ALRT-01/02. */
@Getter
@Setter
@Entity
@Table(name = "user_preferences")
public class UserPreference {

    @Id
    private String userId;
    private String theme = "light";
    private String language = "vi";
    private boolean notifyInApp = true;
    private boolean notifyEmail = false;
    private String syncFrequency = "6h";
    private Instant lastAutoSyncAt;
}
