package com.finwise.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finwise.common.ErrorCode;
import com.finwise.common.GlobalExceptionHandler;
import com.finwise.common.Times;
import com.finwise.entity.User;
import com.finwise.entity.UserSession;
import com.finwise.repo.SessionRepo;
import com.finwise.repo.UserRepo;
import com.finwise.service.ActivityTracker;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Đọc {@code Authorization: Bearer <accessToken>}. Kiểm tra phiên còn hiệu lực và người dùng còn hoạt động
 * (thu hồi phiên / khóa tài khoản có hiệu lực trong ≤ 15 giây nhờ cache ngắn).
 */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    public static final String AUTH_ERROR = "authError";
    private static final long CACHE_MS = 15_000;

    private record CacheEntry(long until, boolean sessionActive, String userStatus) {
    }

    private final JwtService jwt;
    private final SessionRepo sessions;
    private final UserRepo users;
    private final ActivityTracker activity;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    public JwtAuthFilter(JwtService jwt, SessionRepo sessions, UserRepo users, ActivityTracker activity,
                         ObjectMapper mapper, Clock clock) {
        this.jwt = jwt;
        this.sessions = sessions;
        this.users = users;
        this.activity = activity;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** Xóa cache khi phiên bị thu hồi hoặc trạng thái người dùng đổi. */
    public void evict(String sessionId) {
        cache.remove(sessionId);
    }

    public void evictAll() {
        cache.clear();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            chain.doFilter(request, response);
            return;
        }
        JwtService.Parsed parsed = jwt.parse(header.substring(7).trim());
        if (parsed.status() == JwtService.Status.EXPIRED) {
            request.setAttribute(AUTH_ERROR, ErrorCode.TOKEN_EXPIRED);
            chain.doFilter(request, response);
            return;
        }
        if (parsed.status() == JwtService.Status.INVALID || parsed.user().sessionId() == null) {
            request.setAttribute(AUTH_ERROR, ErrorCode.UNAUTHENTICATED);
            chain.doFilter(request, response);
            return;
        }
        AuthUser user = parsed.user();
        CacheEntry entry = lookup(user);
        if (!entry.sessionActive()) {
            request.setAttribute(AUTH_ERROR, ErrorCode.TOKEN_REVOKED);
            chain.doFilter(request, response);
            return;
        }
        if (!"active".equals(entry.userStatus())) {
            GlobalExceptionHandler.write(response, mapper, ErrorCode.ACCOUNT_LOCKED, null);
            return;
        }
        var auth = new UsernamePasswordAuthenticationToken(user, null,
                List.of(new SimpleGrantedAuthority("ROLE_" + user.role().toUpperCase())));
        SecurityContextHolder.getContext().setAuthentication(auth);
        activity.touch(user.id(), user.sessionId());
        chain.doFilter(request, response);
    }

    private CacheEntry lookup(AuthUser user) {
        long now = clock.millis();
        CacheEntry cached = cache.get(user.sessionId());
        if (cached != null && cached.until() > now) {
            return cached;
        }
        Instant instant = clock.instant();
        boolean active = sessions.findById(user.sessionId())
                .filter(s -> s.getUserId().equals(user.id()))
                .map((UserSession s) -> s.active(instant)).orElse(false);
        String status = users.findById(user.id()).map(User::getStatus).orElse("deleted");
        CacheEntry fresh = new CacheEntry(now + CACHE_MS, active, status);
        cache.put(user.sessionId(), fresh);
        if (cache.size() > 50_000) {
            cache.clear();
        }
        return fresh;
    }

    @SuppressWarnings("unused")
    private static String today(Clock clock) {
        return Times.today(clock).toString();
    }
}
