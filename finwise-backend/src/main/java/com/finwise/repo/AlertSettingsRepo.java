package com.finwise.repo;

import com.finwise.entity.AlertSettingsRow;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertSettingsRepo extends JpaRepository<AlertSettingsRow, String> {
}
