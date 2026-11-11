package com.finwise.web;

import com.finwise.common.ApiResponse;
import com.finwise.security.AuthUser;
import com.finwise.service.IdempotencyService;
import com.finwise.service.ReportService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** REP-01 … REP-03. */
@RestController
public class ReportController {

    private final ReportService reports;
    private final IdempotencyService idempotency;

    public ReportController(ReportService reports, IdempotencyService idempotency) {
        this.reports = reports;
        this.idempotency = idempotency;
    }

    @PostMapping("/reports")
    public ResponseEntity<Object> create(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body,
                                         @RequestHeader(value = "Idempotency-Key", required = false) String key) {
        return idempotency.run(u.id(), key, "REP-01",
                () -> ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(reports.create(u.id(), body))));
    }

    @GetMapping("/reports/{reportId}")
    public ApiResponse get(@AuthenticationPrincipal AuthUser u, @PathVariable String reportId) {
        return ApiResponse.of(reports.get(u.id(), reportId));
    }

    @GetMapping("/reports/{reportId}/download")
    public ResponseEntity<byte[]> download(@AuthenticationPrincipal AuthUser u, @PathVariable String reportId) {
        return reports.download(u.id(), reportId);
    }
}
