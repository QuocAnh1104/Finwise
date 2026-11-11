package com.finwise.repo;

import com.finwise.entity.UserSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SessionRepo extends JpaRepository<UserSession, String> {

    Optional<UserSession> findByRefreshTokenHash(String hash);

    Optional<UserSession> findFirstByPreviousTokenHash(String hash);

    @Query("select s from UserSession s where s.userId = :userId and s.revokedAt is null and s.expiresAt > :now order by s.lastActiveAt desc")
    List<UserSession> active(String userId, Instant now);

    @Modifying
    @Query("update UserSession s set s.revokedAt = :now where s.userId = :userId and s.revokedAt is null")
    int revokeAll(String userId, Instant now);

    @Modifying
    @Query("update UserSession s set s.revokedAt = :now where s.userId = :userId and s.id <> :keepId and s.revokedAt is null and s.expiresAt > :now")
    int revokeOthers(String userId, String keepId, Instant now);

    @Modifying
    @Query("delete from UserSession s where s.expiresAt < :before or s.revokedAt < :before")
    int deleteStale(Instant before);
}
