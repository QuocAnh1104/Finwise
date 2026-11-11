package com.finwise.repo;

import com.finwise.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface UserRepo extends JpaRepository<User, String>, org.springframework.data.jpa.repository.JpaSpecificationExecutor<User> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    long countByRole(String role);

    long countByRoleAndCreatedAtBefore(String role, Instant before);

    @Query("select u.createdAt from User u where u.role = 'user' and u.createdAt >= :from")
    List<Instant> createdSince(Instant from);
}
