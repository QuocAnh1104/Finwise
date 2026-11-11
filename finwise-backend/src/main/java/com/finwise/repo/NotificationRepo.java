package com.finwise.repo;

import com.finwise.entity.Notification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface NotificationRepo extends JpaRepository<Notification, String> {

    Optional<Notification> findByIdAndUserId(String id, String userId);

    List<Notification> findByUserIdOrderByCreatedAtDesc(String userId);

    long countByUserIdAndReadAtIsNull(String userId);

    @Modifying
    @Query("update Notification n set n.readAt = :now where n.userId = :userId and n.readAt is null and (:type is null or n.type = :type)")
    int markAllRead(String userId, String type, Instant now);
}
