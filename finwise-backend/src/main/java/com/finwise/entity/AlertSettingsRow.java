package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** Cài đặt cảnh báo (Màn 20) lưu dạng JSON; kênh thông báo lưu ở {@link UserPreference}. */
@Getter
@Setter
@Entity
@Table(name = "alert_settings")
public class AlertSettingsRow {

    @Id
    private String userId;
    private String settingsJson;
    private Instant updatedAt;
}
