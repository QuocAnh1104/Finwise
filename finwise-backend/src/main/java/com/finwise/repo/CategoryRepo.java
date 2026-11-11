package com.finwise.repo;

import com.finwise.entity.Category;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CategoryRepo extends JpaRepository<Category, String> {

    List<Category> findAllByOrderBySortOrder();
}
