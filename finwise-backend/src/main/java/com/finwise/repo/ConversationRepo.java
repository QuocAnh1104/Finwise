package com.finwise.repo;

import com.finwise.entity.Conversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface ConversationRepo extends JpaRepository<Conversation, String> {

    Optional<Conversation> findByIdAndUserId(String id, String userId);

    List<Conversation> findByUserIdOrderByLastMessageAtDesc(String userId);

    @Query("select c from Conversation c where c.userId = :userId and c.searchText like concat('%', :q, '%') order by c.lastMessageAt desc")
    List<Conversation> search(String userId, String q);

    long countByCreatedAtGreaterThanEqual(Instant from);

    long countByCreatedAtBefore(Instant before);
}
