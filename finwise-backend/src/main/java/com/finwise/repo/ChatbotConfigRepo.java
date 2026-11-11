package com.finwise.repo;

import com.finwise.entity.ChatbotConfigVersion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ChatbotConfigRepo extends JpaRepository<ChatbotConfigVersion, Integer> {

    Optional<ChatbotConfigVersion> findFirstByOrderByVersionDesc();
}
