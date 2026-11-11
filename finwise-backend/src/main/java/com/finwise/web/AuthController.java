package com.finwise.web;

import com.finwise.common.ApiResponse;
import com.finwise.security.AuthUser;
import com.finwise.service.AuditService;
import com.finwise.service.AuthService;
import com.finwise.service.HealthService;
import com.finwise.service.SessionService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** SYS-01, AUTH-01 … AUTH-10. */
@RestController
public class AuthController {

    private final AuthService auth;
    private final SessionService sessions;
    private final HealthService health;

    public AuthController(AuthService auth, SessionService sessions, HealthService health) {
        this.auth = auth;
        this.sessions = sessions;
        this.health = health;
    }

    /** SYS-01 */
    @GetMapping("/health")
    public ResponseEntity<ApiResponse> health() {
        Map<String, Object> checks = health.checks();
        boolean dbOk = "ok".equals(checks.get("database"));
        boolean degraded = checks.values().stream().anyMatch(v -> !"ok".equals(v) && !"mock".equals(v));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", !dbOk ? "down" : degraded ? "degraded" : "ok");
        m.put("version", "0.1.0");
        m.put("checks", checks);
        m.put("time", Instant.now());
        return ResponseEntity.status(dbOk ? HttpStatus.OK : HttpStatus.SERVICE_UNAVAILABLE).body(ApiResponse.of(m));
    }

    /** AUTH-01 */
    @PostMapping("/auth/register")
    public ResponseEntity<ApiResponse> register(@RequestBody Map<String, Object> body, HttpServletRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(auth.register(body, AuditService.clientIp(req))));
    }

    /** AUTH-02 */
    @PostMapping("/auth/verify-email")
    public ApiResponse verify(@RequestBody Map<String, Object> body) {
        return ApiResponse.of(auth.verifyEmail(str(body.get("token"))));
    }

    /** AUTH-03 */
    @PostMapping("/auth/resend-verification")
    public ResponseEntity<ApiResponse> resend(@RequestBody Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(auth.resendVerification(str(body.get("email")))));
    }

    /** AUTH-04 */
    @PostMapping("/auth/login")
    public ResponseEntity<ApiResponse> login(@RequestBody Map<String, Object> body, HttpServletRequest req) {
        return withCookie(auth.login(body, req));
    }

    /** AUTH-05 */
    @PostMapping("/auth/2fa/verify")
    public ResponseEntity<ApiResponse> verify2fa(@RequestBody Map<String, Object> body, HttpServletRequest req) {
        return withCookie(auth.verifyMfa(str(body.get("mfaToken")), str(body.get("code")), req));
    }

    /** AUTH-06 */
    @PostMapping("/auth/2fa/resend")
    public ApiResponse resend2fa(@RequestBody Map<String, Object> body) {
        return ApiResponse.of(auth.resendMfa(str(body.get("mfaToken"))));
    }

    /** AUTH-07: cookie refresh_token xoay vòng. */
    @PostMapping("/auth/refresh")
    public ResponseEntity<ApiResponse> refresh(@CookieValue(name = SessionService.COOKIE, required = false) String refresh) {
        try {
            SessionService.Issued issued = auth.refresh(refresh);
            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, sessions.cookie(issued.refreshToken(), issued.cookieTtl()).toString())
                    .body(ApiResponse.of(Map.of("accessToken", issued.accessToken(), "expiresIn", issued.expiresIn())));
        } catch (com.finwise.common.ApiException e) {
            e.header(HttpHeaders.SET_COOKIE, sessions.clearCookie().toString());
            throw e;
        }
    }

    /** AUTH-08: idempotent; thu hồi phiên theo cookie hoặc access token. */
    @PostMapping("/auth/logout")
    public ResponseEntity<Void> logout(@CookieValue(name = SessionService.COOKIE, required = false) String refresh,
                                       @AuthenticationPrincipal AuthUser user) {
        sessions.revokeByRefresh(refresh);
        if (user != null) {
            sessions.revoke(user.sessionId());
        }
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, sessions.clearCookie().toString()).build();
    }

    /** AUTH-09 */
    @PostMapping("/auth/forgot-password")
    public ResponseEntity<ApiResponse> forgot(@RequestBody Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(auth.forgotPassword(str(body.get("email")))));
    }

    /** AUTH-10 */
    @PostMapping("/auth/reset-password")
    public ApiResponse reset(@RequestBody Map<String, Object> body) {
        return ApiResponse.of(auth.resetPassword(body));
    }

    private ResponseEntity<ApiResponse> withCookie(AuthService.LoginResult r) {
        ResponseEntity.BodyBuilder b = ResponseEntity.ok();
        if (r.issued() != null) {
            b.header(HttpHeaders.SET_COOKIE, sessions.cookie(r.issued().refreshToken(), r.issued().cookieTtl()).toString());
        }
        return b.body(ApiResponse.of(r.payload()));
    }

    static String str(Object o) {
        return o == null ? null : o.toString();
    }
}
