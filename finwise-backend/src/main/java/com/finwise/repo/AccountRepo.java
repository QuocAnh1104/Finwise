package com.finwise.repo;

import com.finwise.entity.Account;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface AccountRepo extends JpaRepository<Account, String> {

    Optional<Account> findByIdAndUserId(String id, String userId);

    List<Account> findByUserIdOrderByCreatedAt(String userId);

    @Query("select a from Account a where a.userId = :userId and a.status = 'active' order by a.createdAt")
    List<Account> active(String userId);

    List<Account> findByConnectionId(String connectionId);

    Optional<Account> findByConnectionIdAndPlaidAccountId(String connectionId, String plaidAccountId);

    @Query("select count(a) from Account a where a.userId = :userId and a.status = 'active' and a.type in ('depository', 'credit')")
    long countActive(String userId);

    @Query("select count(a) from Account a where a.status = 'active'")
    long countAllActive();

    @Query("select count(a) from Account a where a.status = 'active' and a.createdAt < :before")
    long countActiveCreatedBefore(Instant before);
}
