package com.finwise.repo;

import com.finwise.entity.SyncJob;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SyncJobRepo extends JpaRepository<SyncJob, String> {

    Optional<SyncJob> findFirstByUserIdAndStatusOrderByStartedAtDesc(String userId, String status);
}
