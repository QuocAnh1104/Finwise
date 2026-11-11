package com.finwise.repo;

import com.finwise.entity.DebtStrategy;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DebtStrategyRepo extends JpaRepository<DebtStrategy, String> {
}
