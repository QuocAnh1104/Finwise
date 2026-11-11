package com.finwise.repo;

import com.finwise.entity.DebtPayment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface DebtPaymentRepo extends JpaRepository<DebtPayment, String> {

    List<DebtPayment> findTop24ByDebtIdOrderByDateDescCreatedAtDesc(String debtId);

    List<DebtPayment> findByDebtIdOrderByDateAscCreatedAtAsc(String debtId);

    boolean existsByDebtIdAndDateAfter(String debtId, LocalDate after);
}
