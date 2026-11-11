package com.finwise.security;

import com.finwise.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;

/** Access token JWT (HS256), sống 15 phút; chứa userId, role và id phiên. */
@Service
public class JwtService {

    public enum Status { VALID, EXPIRED, INVALID }

    public record Parsed(Status status, AuthUser user) {
    }

    private final SecretKey key;
    private final int ttlMinutes;
    private final Clock clock;

    public JwtService(AppProperties props, Clock clock) {
        String secret = props.getJwt().getSecret();
        if (secret == null || secret.length() < 32) {
            throw new IllegalStateException("app.jwt.secret (JWT_SECRET) phải dài ít nhất 32 ký tự");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.ttlMinutes = props.getJwt().getAccessTtlMinutes();
        this.clock = clock;
    }

    public int ttlSeconds() {
        return ttlMinutes * 60;
    }

    public String issue(String userId, String role, String sessionId) {
        Instant now = clock.instant();
        return Jwts.builder()
                .subject(userId)
                .claim("role", role)
                .claim("sid", sessionId)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(ttlSeconds())))
                .signWith(key)
                .compact();
    }

    public Parsed parse(String token) {
        try {
            Claims c = Jwts.parser().verifyWith(key).clock(() -> Date.from(clock.instant())).build()
                    .parseSignedClaims(token).getPayload();
            return new Parsed(Status.VALID, new AuthUser(c.getSubject(), c.get("role", String.class), c.get("sid", String.class)));
        } catch (ExpiredJwtException e) {
            return new Parsed(Status.EXPIRED, null);
        } catch (JwtException | IllegalArgumentException e) {
            return new Parsed(Status.INVALID, null);
        }
    }
}
