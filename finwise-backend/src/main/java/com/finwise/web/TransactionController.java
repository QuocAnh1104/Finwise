package com.finwise.web;

import com.finwise.common.ApiResponse;
import com.finwise.entity.SyncJob;
import com.finwise.security.AuthUser;
import com.finwise.service.SyncService;
import com.finwise.service.TransactionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** TX-01 … TX-08. */
@RestController
public class TransactionController {

    private final TransactionService transactions;
    private final SyncService sync;

    public TransactionController(TransactionService transactions, SyncService sync) {
        this.transactions = transactions;
        this.sync = sync;
    }

    @GetMapping("/transactions")
    public ApiResponse list(@AuthenticationPrincipal AuthUser u,
                            @RequestParam(required = false) String q,
                            @RequestParam(required = false) List<String> accountId,
                            @RequestParam(required = false) List<String> categoryId,
                            @RequestParam(required = false) String type,
                            @RequestParam(required = false) String dateFrom,
                            @RequestParam(required = false) String dateTo,
                            @RequestParam(required = false) Long amountMin,
                            @RequestParam(required = false) Long amountMax,
                            @RequestParam(required = false) String status,
                            @RequestParam(required = false) String scope,
                            @RequestParam(required = false) Integer page,
                            @RequestParam(required = false) Integer pageSize) {
        var f = TransactionService.filter(q, accountId, categoryId, type, dateFrom, dateTo, amountMin, amountMax, status, scope);
        Map<String, Object> r = transactions.list(u.id(), f, page, pageSize);
        return ApiResponse.of(r.get("data"), r.get("meta"));
    }

    @GetMapping("/transactions/summary-by-category")
    public ApiResponse summary(@AuthenticationPrincipal AuthUser u,
                               @RequestParam(required = false) String q,
                               @RequestParam(required = false) List<String> accountId,
                               @RequestParam(required = false) List<String> categoryId,
                               @RequestParam(required = false) String type,
                               @RequestParam(required = false) String dateFrom,
                               @RequestParam(required = false) String dateTo,
                               @RequestParam(required = false) Long amountMin,
                               @RequestParam(required = false) Long amountMax,
                               @RequestParam(required = false) String period) {
        var f = TransactionService.filter(q, accountId, categoryId, type, dateFrom, dateTo, amountMin, amountMax, null);
        return ApiResponse.of(transactions.summaryByCategory(u.id(), f, period));
    }

    @GetMapping("/transactions/recurring")
    public ApiResponse recurring(@AuthenticationPrincipal AuthUser u) {
        Map<String, Object> r = transactions.recurring(u.id());
        return ApiResponse.of(r.get("data"), r.get("meta"));
    }

    @GetMapping("/transactions/export")
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal AuthUser u,
                                         @RequestParam(required = false) String q,
                                         @RequestParam(required = false) List<String> accountId,
                                         @RequestParam(required = false) List<String> categoryId,
                                         @RequestParam(required = false) String type,
                                         @RequestParam(required = false) String dateFrom,
                                         @RequestParam(required = false) String dateTo,
                                         @RequestParam(required = false) Long amountMin,
                                         @RequestParam(required = false) Long amountMax,
                                         @RequestParam(required = false) String status,
                                         @RequestParam(required = false) String scope) {
        var f = TransactionService.filter(q, accountId, categoryId, type, dateFrom, dateTo, amountMin, amountMax, status, scope);
        return transactions.export(u.id(), f);
    }

    @GetMapping("/transactions/{transactionId}")
    public ApiResponse get(@AuthenticationPrincipal AuthUser u, @PathVariable String transactionId) {
        return ApiResponse.of(transactions.get(u.id(), transactionId));
    }

    @PatchMapping("/transactions/{transactionId}")
    public ApiResponse update(@AuthenticationPrincipal AuthUser u, @PathVariable String transactionId,
                              @RequestBody Map<String, Object> body) {
        return ApiResponse.of(transactions.update(u.id(), transactionId, body));
    }

    @GetMapping("/categories")
    public ApiResponse categories() {
        return ApiResponse.of(transactions.categories());
    }

    /** TX-08 */
    @PostMapping("/sync")
    public ResponseEntity<ApiResponse> sync(@AuthenticationPrincipal AuthUser u, @RequestBody(required = false) Map<String, Object> body) {
        String connectionId = body == null || body.get("connectionId") == null ? null : body.get("connectionId").toString();
        SyncJob job = sync.startJob(u.id(), connectionId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("jobId", job.getId());
        m.put("status", job.getStatus());
        m.put("startedAt", job.getStartedAt());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(m));
    }
}
