package com.finwise.repo;

import com.finwise.entity.RagCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RagCategoryRepo extends JpaRepository<RagCategory, String> {

    Optional<RagCategory> findByNameKey(String nameKey);

    List<RagCategory> findAllByOrderByCreatedAt();
}
