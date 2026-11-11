package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "messages")
public class Message extends UuidEntity {

    private String conversationId;
    private String userId;
    /** user | assistant */
    private String role;
    private String content;
    /** text | voice */
    private String inputMode;
    private String intent;
    private String sourcesJson;
    /** Đoạn RAG đã truy xuất kèm điểm (để kiểm tra lý do trả lời) */
    private String retrievalJson;
    /** up | down | null */
    private String feedbackRating;
    private String feedbackComment;
    private String clientMessageId;
    private Integer latencyMs;
    private Instant createdAt;
}
