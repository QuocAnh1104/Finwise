package com.finwise.repo;

import com.finwise.entity.BankConnection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;

public interface BankConnectionRepo extends JpaRepository<BankConnection, String> {

    Optional<BankConnection> findByIdAndUserId(String id, String userId);

    List<BankConnection> findByUserIdOrderByCreatedAt(String userId);

    @Query("select c from BankConnection c where c.userId = :userId and c.status <> 'disconnected' order by c.createdAt")
    List<BankConnection> connected(String userId);

    @Query("select c from BankConnection c where c.status <> 'disconnected'")
    List<BankConnection> allConnected();

    List<BankConnection> findByPlaidItemId(String itemId);
}
