package com.finwise.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.finwise.entity.AuditLog;
import com.finwise.entity.User;
import com.finwise.repo.AuditLogRepo;
import com.finwise.repo.UserRepo;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Clock;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Nhật ký kiểm toán dùng chung (M0). Dữ liệu nhạy cảm (mật khẩu, token, mã, số tài khoản đầy đủ) luôn được che
 * trước khi ghi (API_CONTRACT ADM-22).
 */
@Slf4j
@Service
public class AuditService {

    private static final Set<String> SENSITIVE = Set.of("password", "currentpassword", "newpassword", "confirmpassword",
            "token", "accesstoken", "refreshtoken", "publictoken", "mfatoken", "code", "secret", "otp", "backupcodes",
            "authorization", "access_token", "public_token", "apikey");
    private static final Pattern LONG_NUMBER = Pattern.compile("\\b\\d{9,}\\b");

    private final AuditLogRepo repo;
    private final UserRepo users;
    private final ObjectMapper mapper;
    private final Clock clock;

    public AuditService(AuditLogRepo repo, UserRepo users, ObjectMapper mapper, Clock clock) {
        this.repo = repo;
        this.users = users;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void log(String userId, String event, String description, String level, Object detail) {
        try {
            AuditLog a = new AuditLog();
            a.setCreatedAt(clock.instant());
            a.setEvent(event);
            a.setDescription(description.length() > 500 ? description.substring(0, 500) : description);
            a.setLevel(level);
            a.setIp(currentIp());
            if (userId != null) {
                User u = users.findById(userId).orElse(null);
                if (u != null) {
                    a.setUserId(u.getId());
                    a.setUserName(u.getFullName());
                    a.setUserEmail(u.getEmail());
                }
            }
            if (detail != null) {
                a.setDetailJson(mapper.writeValueAsString(mask(mapper.valueToTree(detail))));
            }
            repo.save(a);
        } catch (Exception e) {
            log.warn("Không ghi được nhật ký {}: {}", event, e.getMessage());
        }
    }

    public void info(String userId, String event, String description) {
        log(userId, event, description, "info", null);
    }

    public void info(String userId, String event, String description, Object detail) {
        log(userId, event, description, "info", detail);
    }

    public void warn(String userId, String event, String description, Object detail) {
        log(userId, event, description, "warning", detail);
    }

    public void error(String userId, String event, String description, Object detail) {
        log(userId, event, description, "error", detail);
    }

    /** Lỗi 5xx không mong đợi. */
    public void systemError(HttpServletRequest request, Exception e) {
        String userId = null;
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof com.finwise.security.AuthUser u) {
            userId = u.id();
        }
        log(userId, "system.error", "Lỗi hệ thống: " + e.getClass().getSimpleName(), "error",
                Map.of("request", Map.of("method", request.getMethod(), "path", request.getRequestURI()),
                        "response", Map.of("status", 500, "error", Map.of("code", "INTERNAL_ERROR"))));
    }

    /** Che giá trị theo tên trường nhạy cảm và số dài (số tài khoản, số thẻ). */
    JsonNode mask(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            Iterator<Map.Entry<String, JsonNode>> it = obj.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                if (SENSITIVE.contains(e.getKey().toLowerCase(Locale.ROOT))) {
                    e.setValue(TextNode.valueOf("***"));
                } else {
                    e.setValue(mask(e.getValue()));
                }
            }
            return obj;
        }
        if (node != null && node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                ((com.fasterxml.jackson.databind.node.ArrayNode) node).set(i, mask(node.get(i)));
            }
            return node;
        }
        if (node != null && node.isTextual()) {
            return TextNode.valueOf(LONG_NUMBER.matcher(node.asText()).replaceAll(m ->
                    "****" + m.group().substring(m.group().length() - 4)));
        }
        return node;
    }

    public static String currentIp() {
        var attrs = RequestContextHolder.getRequestAttributes();
        if (attrs instanceof ServletRequestAttributes s) {
            return clientIp(s.getRequest());
        }
        return null;
    }

    public static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
