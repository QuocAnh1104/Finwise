package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "rag_documents")
public class RagDocument extends UuidEntity {

    private String title;
    private String fileName;
    private String fileType;
    private long sizeBytes;
    private String categoryId;
    private String storagePath;
    private String contentHash;
    /** processing | indexed | failed */
    private String status;
    private int chunkCount;
    private String errorMessage;
    private String uploadedBy;
    private Instant uploadedAt;
    private Instant indexedAt;
}
