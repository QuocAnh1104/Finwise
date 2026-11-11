package com.finwise.repo;

import com.finwise.entity.Debt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DebtRepo extends JpaRepository<Debt, String> {

    Optional<Debt> findByIdAndUserId(String id, String userId);

    List<Debt> findByUserIdOrderByCreatedAt(String userId);

    List<Debt> findByUserIdAndStatus(String userId, String status);

    Optional<Debt> findByUserIdAndExternalId(String userId, String externalId);
}
