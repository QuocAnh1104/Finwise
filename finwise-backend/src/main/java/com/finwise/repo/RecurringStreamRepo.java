package com.finwise.repo;

import com.finwise.entity.RecurringStream;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RecurringStreamRepo extends JpaRepository<RecurringStream, String> {

    List<RecurringStream> findByUserIdOrderByNextExpectedDate(String userId);

    List<RecurringStream> findByUserId(String userId);
}
