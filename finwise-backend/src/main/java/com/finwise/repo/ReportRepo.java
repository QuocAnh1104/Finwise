package com.finwise.repo;

import com.finwise.entity.Report;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ReportRepo extends JpaRepository<Report, String> {

    Optional<Report> findByIdAndUserId(String id, String userId);

    List<Report> findByExpiresAtBefore(Instant now);

    List<Report> findByUserId(String userId);
}
