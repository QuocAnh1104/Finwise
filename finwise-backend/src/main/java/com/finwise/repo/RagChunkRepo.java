package com.finwise.repo;

import com.finwise.entity.RagChunk;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

public interface RagChunkRepo extends JpaRepository<RagChunk, String> {

    Page<RagChunk> findByDocumentIdOrderByChunkIndex(String documentId, Pageable pageable);

    List<RagChunk> findByIdIn(Collection<String> ids);

    @Modifying
    @Query("delete from RagChunk c where c.documentId = :documentId")
    int deleteByDocument(String documentId);
}
