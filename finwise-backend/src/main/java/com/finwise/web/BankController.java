package com.finwise.web;

import com.finwise.common.ApiResponse;
import com.finwise.common.ErrorCode;
import com.finwise.common.GlobalExceptionHandler;
import com.finwise.security.AuthUser;
import com.finwise.service.BankService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** BANK-01 … BANK-07, ACC-01 … ACC-05. */
@RestController
public class BankController {

    private final BankService bank;

    public BankController(BankService bank) {
        this.bank = bank;
    }

    @PostMapping("/plaid/link-token")
    public ApiResponse linkToken(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(bank.linkToken(u.id()));
    }

    @PostMapping("/plaid/exchange-token")
    public ResponseEntity<ApiResponse> exchange(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(bank.exchange(u.id(), body)));
    }

    /**
     * Chỉ dùng khi phát triển (không thuộc contract): tạo public_token không cần Plaid Link UI.
     * Chế độ mock: {@code institutionId} ∈ ins_vcb, ins_tcb, ins_mb, ins_bidv, ins_vpb, ins_acb.
     */
    @PostMapping("/plaid/sandbox/public-token")
    public ApiResponse sandboxToken(@RequestBody(required = false) Map<String, Object> body) {
        Object inst = body == null ? null : body.get("institutionId");
        return ApiResponse.of(bank.sandboxPublicToken(inst == null ? null : inst.toString()));
    }

    /** Chỉ dùng khi phát triển (không thuộc contract): giả lập ngân hàng yêu cầu đăng nhập lại. */
    @PostMapping("/plaid/sandbox/reset-login")
    public ApiResponse sandboxResetLogin(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body) {
        Object id = body.get("connectionId");
        return ApiResponse.of(bank.sandboxResetLogin(u.id(), id == null ? "" : id.toString()));
    }

    /** BANK-07: Plaid gọi vào; trả 200 nhanh rồi xử lý nền. Chữ ký sai trả 401. */
    @PostMapping("/plaid/webhook")
    public ResponseEntity<Object> webhook(@RequestBody String body,
                                          @RequestHeader(value = "Plaid-Verification", required = false) String verification) {
        if (!bank.webhook(body, verification)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(GlobalExceptionHandler.body(ErrorCode.UNAUTHENTICATED, null, null));
        }
        return ResponseEntity.ok(Map.of());
    }

    @PostMapping("/bank-connections/{connectionId}/link-token")
    public ApiResponse updateLinkToken(@AuthenticationPrincipal AuthUser u, @PathVariable String connectionId) {
        return ApiResponse.of(bank.updateLinkToken(u.id(), connectionId));
    }

    @GetMapping("/bank-connections")
    public ApiResponse connections(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(bank.listConnections(u.id()));
    }

    @GetMapping("/bank-connections/{connectionId}")
    public ApiResponse connection(@AuthenticationPrincipal AuthUser u, @PathVariable String connectionId) {
        return ApiResponse.of(bank.getConnection(u.id(), connectionId));
    }

    @DeleteMapping("/bank-connections/{connectionId}")
    public ResponseEntity<Void> disconnect(@AuthenticationPrincipal AuthUser u, @PathVariable String connectionId) {
        bank.disconnect(u.id(), connectionId);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/accounts")
    public ApiResponse accounts(@AuthenticationPrincipal AuthUser u,
                                @RequestParam(defaultValue = "false") boolean includeDisconnected) {
        return ApiResponse.of(bank.listAccounts(u.id(), includeDisconnected));
    }

    @PostMapping("/accounts/refresh")
    public ApiResponse refreshAll(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(bank.refreshAll(u.id()));
    }

    @GetMapping("/accounts/{accountId}")
    public ApiResponse account(@AuthenticationPrincipal AuthUser u, @PathVariable String accountId) {
        return ApiResponse.of(bank.accountDetail(u.id(), accountId));
    }

    @GetMapping("/accounts/{accountId}/balance-history")
    public ApiResponse history(@AuthenticationPrincipal AuthUser u, @PathVariable String accountId,
                               @RequestParam(required = false) String range) {
        return ApiResponse.of(bank.balanceHistory(u.id(), accountId, range));
    }

    @PostMapping("/accounts/{accountId}/refresh")
    public ApiResponse refresh(@AuthenticationPrincipal AuthUser u, @PathVariable String accountId) {
        return ApiResponse.of(bank.refreshAccount(u.id(), accountId));
    }
}
