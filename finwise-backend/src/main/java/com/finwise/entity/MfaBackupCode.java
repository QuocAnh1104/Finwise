package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "mfa_backup_codes")
public class MfaBackupCode extends UuidEntity {

    private String userId;
    private String codeHash;
    private Instant usedAt;
}
