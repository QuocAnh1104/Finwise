package com.finwise.service;

import com.finwise.common.ApiException;
import com.finwise.common.ErrorCode;
import com.finwise.common.Ids;
import com.finwise.config.AppProperties;
import com.finwise.entity.User;
import com.finwise.entity.UserSession;
import com.finwise.repo.SessionRepo;
import com.finwise.security.JwtAuthFilter;
import com.finwise.security.JwtService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

/**
 * TokenService + SessionService (M1): phát access token, refresh token xoay vòng lưu băm, phát hiện dùng lại,
 * thu hồi phiên. Refresh token nằm trong cookie {@code refresh_token} httpOnly; Secure; SameSite=Strict.
 */
@Service
public class SessionService {

    public static final String COOKIE = "refresh_token";
    public static final String COOKIE_PATH = "/api/v1/auth";

    public record Issued(String accessToken, int expiresIn, String refreshToken, UserSession session, Duration cookieTtl) {
    }

    private final SessionRepo sessions;
    private final JwtService jwt;
    private final AppProperties props;
    private final JwtAuthFilter filter;
    private final Clock clock;

    public SessionService(SessionRepo sessions, JwtService jwt, AppProperties props, JwtAuthFilter filter, Clock clock) {
        this.sessions = sessions;
        this.jwt = jwt;
        this.props = props;
        this.filter = filter;
        this.clock = clock;
    }

    @Transactional
    public Issued create(User user, boolean rememberMe, HttpServletRequest request) {
        Instant now = clock.instant();
        Duration ttl = Duration.ofDays(rememberMe ? props.getJwt().getRefreshRememberTtlDays() : props.getJwt().getRefreshTtlDays());
        String refresh = Ids.token(32);
        UserSession s = new UserSession();
        s.setUserId(user.getId());
        s.setRefreshTokenHash(Ids.sha256(refresh));
        s.setRememberMe(rememberMe);
        s.setCreatedAt(now);
        s.setLastActiveAt(now);
        s.setExpiresAt(now.plus(ttl));
        if (request != null) {
            String ua = request.getHeader("User-Agent");
            s.setDevice(device(ua));
            s.setBrowser(browser(ua));
            s.setIp(AuditService.clientIp(request));
        }
        sessions.save(s);
        return new Issued(jwt.issue(user.getId(), user.getRole(), s.getId()), jwt.ttlSeconds(), refresh, s, ttl);
    }

    /** AUTH-07: xoay vòng refresh token. Dùng lại token cũ → thu hồi phiên và trả TOKEN_REVOKED. */
    @Transactional(noRollbackFor = ApiException.class)
    public Issued rotate(String refreshToken, java.util.function.Function<String, User> userLoader) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new ApiException(ErrorCode.TOKEN_REVOKED);
        }
        Instant now = clock.instant();
        String hash = Ids.sha256(refreshToken);
        UserSession s = sessions.findByRefreshTokenHash(hash).orElse(null);
        if (s == null) {
            sessions.findFirstByPreviousTokenHash(hash).ifPresent(reused -> {
                reused.setRevokedAt(now);
                filter.evict(reused.getId());
            });
            throw new ApiException(ErrorCode.TOKEN_REVOKED);
        }
        if (!s.active(now)) {
            throw new ApiException(ErrorCode.TOKEN_REVOKED);
        }
        User user = userLoader.apply(s.getUserId());
        if (user == null || !"active".equals(user.getStatus())) {
            s.setRevokedAt(now);
            throw new ApiException(ErrorCode.TOKEN_REVOKED);
        }
        String next = Ids.token(32);
        s.setPreviousTokenHash(hash);
        s.setRefreshTokenHash(Ids.sha256(next));
        s.setLastActiveAt(now);
        Duration ttl = Duration.between(now, s.getExpiresAt());
        return new Issued(jwt.issue(user.getId(), user.getRole(), s.getId()), jwt.ttlSeconds(), next, s, ttl);
    }

    @Transactional
    public void revokeByRefresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return;
        }
        sessions.findByRefreshTokenHash(Ids.sha256(refreshToken)).ifPresent(s -> {
            if (s.getRevokedAt() == null) {
                s.setRevokedAt(clock.instant());
            }
            filter.evict(s.getId());
        });
    }

    @Transactional
    public void revoke(String sessionId) {
        sessions.findById(sessionId).ifPresent(s -> {
            if (s.getRevokedAt() == null) {
                s.setRevokedAt(clock.instant());
            }
        });
        filter.evict(sessionId);
    }

    @Transactional
    public int revokeAll(String userId) {
        int n = sessions.revokeAll(userId, clock.instant());
        filter.evictAll();
        return n;
    }

    @Transactional
    public int revokeOthers(String userId, String keepSessionId) {
        int n = sessions.revokeOthers(userId, keepSessionId, clock.instant());
        filter.evictAll();
        return n;
    }

    public ResponseCookie cookie(String value, Duration ttl) {
        return ResponseCookie.from(COOKIE, value)
                .httpOnly(true)
                .secure(props.getJwt().isCookieSecure())
                .sameSite("Strict")
                .path(COOKIE_PATH)
                .maxAge(ttl)
                .build();
    }

    public ResponseCookie clearCookie() {
        return cookie("", Duration.ZERO);
    }

    static String device(String ua) {
        if (ua == null) {
            return "Không rõ";
        }
        String u = ua.toLowerCase(Locale.ROOT);
        if (u.contains("iphone")) return "iPhone";
        if (u.contains("ipad")) return "iPad";
        if (u.contains("android")) return "Android";
        if (u.contains("mac os x") || u.contains("macintosh")) return "Mac";
        if (u.contains("windows")) return "Windows PC";
        if (u.contains("linux")) return "Linux";
        return "Không rõ";
    }

    static String browser(String ua) {
        if (ua == null) {
            return "Không rõ";
        }
        var m = java.util.regex.Pattern.compile("(Edg|OPR|Chrome|Firefox|Version)/(\\d+)").matcher(ua);
        String name = null;
        String version = null;
        while (m.find()) {
            String n = m.group(1);
            if (n.equals("Edg") || n.equals("OPR") || name == null || (n.equals("Version") && ua.contains("Safari") && !ua.contains("Chrome"))) {
                name = n;
                version = m.group(2);
                if (n.equals("Edg") || n.equals("OPR")) {
                    break;
                }
            }
        }
        if (name == null) {
            return ua.contains("PostmanRuntime") ? "Postman" : "Không rõ";
        }
        return switch (name) {
            case "Edg" -> "Edge " + version;
            case "OPR" -> "Opera " + version;
            case "Version" -> "Safari";
            default -> name + " " + version;
        };
    }
}
