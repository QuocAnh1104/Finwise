package com.finwise.repo;

import com.finwise.entity.RagDocument;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RagDocumentRepo extends JpaRepository<RagDocument, String> {

    Optional<RagDocument> findByContentHash(String hash);

    List<RagDocument> findAllByOrderByUploadedAtDesc();

    long countByStatus(String status);

    long countByCategoryId(String categoryId);

    @Query("select max(d.indexedAt) from RagDocument d")
    Instant lastIndexedAt();

    @Query("select coalesce(sum(d.chunkCount), 0) from RagDocument d where d.status = 'indexed'")
    long indexedChunkCount();
}
