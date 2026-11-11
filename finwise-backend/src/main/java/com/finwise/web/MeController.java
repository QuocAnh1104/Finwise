package com.finwise.web;

import com.finwise.common.ApiResponse;
import com.finwise.security.AuthUser;
import com.finwise.service.SessionService;
import com.finwise.service.UserService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/** USER-01 … USER-04, SEC-01 … SEC-08, SET-01, SET-02. */
@RestController
public class MeController {

    private final UserService users;
    private final SessionService sessions;

    public MeController(UserService users, SessionService sessions) {
        this.users = users;
        this.sessions = sessions;
    }

    @GetMapping("/me")
    public ApiResponse me(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(users.me(u.id()));
    }

    @PatchMapping("/me")
    public ApiResponse update(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body) {
        return ApiResponse.of(users.updateProfile(u.id(), body));
    }

    @PutMapping("/me/avatar")
    public ApiResponse avatar(@AuthenticationPrincipal AuthUser u, @RequestParam(value = "file", required = false) MultipartFile file) {
        return ApiResponse.of(users.avatar(u.id(), file));
    }

    /** USER-04 (DELETE có body). */
    @DeleteMapping("/me")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUser u, @RequestBody(required = false) Map<String, Object> body) {
        users.deleteAccount(u.id(), body == null ? Map.of() : body);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, sessions.clearCookie().toString()).build();
    }

    /** USER-04 phương án thay thế khi thư viện HTTP không gửi được body với DELETE (API_CONTRACT §14 điểm 10). */
    @PostMapping("/me/delete")
    public ResponseEntity<Void> deletePost(@AuthenticationPrincipal AuthUser u, @RequestBody(required = false) Map<String, Object> body) {
        return delete(u, body);
    }

    @PostMapping("/me/password")
    public ApiResponse password(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body) {
        return ApiResponse.of(users.changePassword(u.id(), u.sessionId(), body));
    }

    @GetMapping("/me/security")
    public ApiResponse security(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(users.security(u.id()));
    }

    @PostMapping("/me/2fa/enable")
    public ApiResponse enable(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body) {
        return ApiResponse.of(users.enable2fa(u.id(), body));
    }

    @PostMapping("/me/2fa/confirm")
    public ApiResponse confirm(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body) {
        return ApiResponse.of(users.confirm2fa(u.id(), body));
    }

    @PostMapping("/me/2fa/disable")
    public ApiResponse disable(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body) {
        return ApiResponse.of(users.disable2fa(u.id(), body));
    }

    @GetMapping("/me/sessions")
    public ApiResponse sessions(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(users.sessions(u.id(), u.sessionId()));
    }

    @DeleteMapping("/me/sessions/{sessionId}")
    public ResponseEntity<Void> revoke(@AuthenticationPrincipal AuthUser u, @PathVariable String sessionId) {
        users.revokeSession(u.id(), u.sessionId(), sessionId);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/me/sessions")
    public ApiResponse revokeOthers(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(users.revokeOthers(u.id(), u.sessionId()));
    }

    @GetMapping("/me/preferences")
    public ApiResponse preferences(@AuthenticationPrincipal AuthUser u) {
        return ApiResponse.of(users.preferences(u.id()));
    }

    @PatchMapping("/me/preferences")
    public ApiResponse updatePreferences(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body) {
        return ApiResponse.of(users.updatePreferences(u.id(), body));
    }
}
