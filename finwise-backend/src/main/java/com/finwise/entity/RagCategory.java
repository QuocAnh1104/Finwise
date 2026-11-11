package com.finwise.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

@Getter
@Setter
@Entity
@Table(name = "rag_categories")
public class RagCategory extends UuidEntity {

    private String name;
    /** Tên viết thường để chống trùng không phân biệt hoa thường */
    private String nameKey;
    private Instant createdAt;
}
