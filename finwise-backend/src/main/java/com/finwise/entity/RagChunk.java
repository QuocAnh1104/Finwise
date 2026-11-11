package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Entity
@Table(name = "rag_chunks")
public class RagChunk extends UuidEntity {

    private String documentId;
    private int chunkIndex;
    private String heading;
    private Integer pageNumber;
    private String content;
    private int tokenCount;
}
