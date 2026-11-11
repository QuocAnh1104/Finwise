package com.finwise.repo;

import com.finwise.entity.EmailToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface EmailTokenRepo extends JpaRepository<EmailToken, String> {

    Optional<EmailToken> findByTokenHashAndPurpose(String tokenHash, String purpose);

    @Modifying
    @Query("update EmailToken t set t.usedAt = :now where t.userId = :userId and t.purpose = :purpose and t.usedAt is null")
    int invalidateAll(String userId, String purpose, Instant now);

    @Modifying
    @Query("delete from EmailToken t where t.expiresAt < :now")
    int deleteExpired(Instant now);
}
