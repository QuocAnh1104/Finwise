package com.finwise.repo;

import com.finwise.entity.Message;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface MessageRepo extends JpaRepository<Message, String> {

    List<Message> findByConversationIdOrderByCreatedAtAsc(String conversationId);

    Optional<Message> findByIdAndUserId(String id, String userId);

    Optional<Message> findFirstByConversationIdAndClientMessageId(String conversationId, String clientMessageId);

    @Query("select m from Message m where m.role = 'user' and m.createdAt >= :from")
    List<Message> userMessagesSince(Instant from);

    @Query("select m.conversationId, m.createdAt from Message m where m.role = 'user' and m.createdAt >= :from")
    List<Object[]> userMessageTimesSince(Instant from);

    @Query("select m.feedbackRating, count(m) from Message m where m.feedbackRating is not null and m.createdAt >= :from group by m.feedbackRating")
    List<Object[]> feedbackCounts(Instant from);
}
