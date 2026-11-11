package com.finwise.repo;

import com.finwise.entity.MfaBackupCode;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface MfaBackupCodeRepo extends JpaRepository<MfaBackupCode, String> {

    Optional<MfaBackupCode> findFirstByUserIdAndCodeHashAndUsedAtIsNull(String userId, String codeHash);

    long countByUserIdAndUsedAtIsNull(String userId);

    @Modifying
    @Query("delete from MfaBackupCode c where c.userId = :userId")
    int deleteAllForUser(String userId);
}
