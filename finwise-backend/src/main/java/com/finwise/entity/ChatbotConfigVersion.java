package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/** Cấu hình chatbot có phiên bản (F33): bản có version lớn nhất là bản đang dùng. */
@Getter
@Setter
@Entity
@Table(name = "chatbot_config_versions")
public class ChatbotConfigVersion {

    @Id
    private int version;
    private String llmModel;
    private String promptTemplate;
    private double confidenceThreshold;
    @jakarta.persistence.Column(name = "retrieval_top_k")
    private int retrievalTopK;
    private Instant updatedAt;
    private String updatedBy;
}
