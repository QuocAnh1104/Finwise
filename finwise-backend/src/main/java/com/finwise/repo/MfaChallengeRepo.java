package com.finwise.repo;

import com.finwise.entity.MfaChallenge;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;

public interface MfaChallengeRepo extends JpaRepository<MfaChallenge, String> {

    Optional<MfaChallenge> findByTokenHash(String tokenHash);

    Optional<MfaChallenge> findFirstByUserIdAndPurposeAndUsedAtIsNullOrderByCreatedAtDesc(String userId, String purpose);

    @Modifying
    @Query("delete from MfaChallenge c where c.expiresAt < :now")
    int deleteExpired(Instant now);
}
