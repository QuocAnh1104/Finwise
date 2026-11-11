package com.finwise.web;

import com.finwise.common.ApiResponse;
import com.finwise.security.AuthUser;
import com.finwise.service.DebtService;
import com.finwise.service.FinanceHealthService;
import com.finwise.service.IdempotencyService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** DEBT-01 … DEBT-12, FIN-01. */
@RestController
public class DebtController {

    private final DebtService debts;
    private final FinanceHealthService health;
    private final IdempotencyService idempotency;

    public DebtController(DebtService debts, FinanceHealthService health, IdempotencyService idempotency) {
        this.debts = debts;
        this.health = health;
        this.idempotency = idempotency;
    }

    @GetMapping("/debts")
    public ApiResponse list(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(debts.overview(u.id()));
    }

    @PostMapping("/debts")
    public ResponseEntity<Object> create(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        return idempotency.run(u.id(), key, "DEBT-02",
                () -> ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(debts.create(u.id(), body))));
    }

    @PostMapping("/debts/strategies/compare")
    public ApiResponse compare(@AuthenticationPrincipal AuthUser u, @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.of(debts.compare(u.id(), body == null ? Map.of() : body, true));
    }

    @PutMapping("/debts/strategies/active")
    public ApiResponse apply(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body) {
        return ApiResponse.of(debts.applyStrategy(u.id(), body));
    }

    @GetMapping("/debts/strategies/active")
    public ApiResponse active(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(debts.activeStrategy(u.id()));
    }

    @PostMapping("/debts/sync-liabilities")
    public ApiResponse syncLiabilities(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(debts.syncLiabilities(u.id()));
    }

    @GetMapping("/debts/{debtId}")
    public ApiResponse get(@AuthenticationPrincipal AuthUser u, @PathVariable String debtId) {
        return ApiResponse.of(debts.detail(u.id(), debtId));
    }

    @PatchMapping("/debts/{debtId}")
    public ApiResponse update(@AuthenticationPrincipal AuthUser u, @PathVariable String debtId, @RequestBody Map<String, Object> body) {
        return ApiResponse.of(debts.update(u.id(), debtId, body));
    }

    @DeleteMapping("/debts/{debtId}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUser u, @PathVariable String debtId) {
        debts.delete(u.id(), debtId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/debts/{debtId}/payments")
    public ResponseEntity<Object> pay(@AuthenticationPrincipal AuthUser u, @PathVariable String debtId, @RequestBody Map<String, Object> body,
                                      @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        return idempotency.run(u.id(), key, "DEBT-06:" + debtId,
                () -> ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(debts.pay(u.id(), debtId, body))));
    }

    @PostMapping("/debts/{debtId}/calculate")
    public ApiResponse calculate(@AuthenticationPrincipal AuthUser u, @PathVariable String debtId,
                                 @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.of(debts.calculate(u.id(), debtId, body == null ? Map.of() : body));
    }

    @GetMapping("/debts/{debtId}/schedule/export")
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal AuthUser u, @PathVariable String debtId,
                                         @RequestParam(required = false) Long monthlyPayment) {
        return debts.exportSchedule(u.id(), debtId, monthlyPayment);
    }

    @GetMapping("/finance/health")
    public ApiResponse health(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(health.health(u.id()));
    }
}
