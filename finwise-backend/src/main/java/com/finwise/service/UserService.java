package com.finwise.service;

import com.finwise.common.ApiException;
import com.finwise.common.Body;
import com.finwise.common.Checks;
import com.finwise.common.ErrorCode;
import com.finwise.common.Ids;
import com.finwise.common.Lang;
import com.finwise.config.AppProperties;
import com.finwise.entity.MfaBackupCode;
import com.finwise.entity.MfaChallenge;
import com.finwise.entity.Report;
import com.finwise.entity.User;
import com.finwise.entity.UserPreference;
import com.finwise.entity.UserSession;
import com.finwise.repo.AuditLogRepo;
import com.finwise.repo.MfaBackupCodeRepo;
import com.finwise.repo.MfaChallengeRepo;
import com.finwise.repo.ReportRepo;
import com.finwise.repo.SessionRepo;
import com.finwise.repo.UserPreferenceRepo;
import com.finwise.repo.UserRepo;
import com.finwise.security.JwtAuthFilter;
import com.finwise.security.Totp;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** M1 — UserService, MfaService, SessionService (API), AccountDeletionService: USER-01..04, SEC-01..08, SET-01..02. */
@Service
public class UserService {

    private static final Set<String> PROFILE_EDITABLE = Set.of("fullName", "phone", "dateOfBirth", "gender", "address", "language");
    private static final Set<String> PROFILE_READ_ONLY = Set.of("email", "currency", "role", "status", "id", "emailVerified",
            "twoFactorEnabled", "createdAt", "avatarUrl");
    private static final long AVATAR_MAX = 2L * 1024 * 1024;

    private final UserRepo users;
    private final UserPreferenceRepo preferences;
    private final SessionRepo sessions;
    private final MfaChallengeRepo challenges;
    private final MfaBackupCodeRepo backupCodes;
    private final ReportRepo reports;
    private final AuditLogRepo auditLogs;
    private final SessionService sessionService;
    private final AuthService authService;
    private final BankService bank;
    private final NotificationService notifications;
    private final StorageService storage;
    private final MailService mail;
    private final AuditService audit;
    private final PasswordEncoder encoder;
    private final JwtAuthFilter jwtFilter;
    private final AppProperties props;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public UserService(UserRepo users, UserPreferenceRepo preferences, SessionRepo sessions, MfaChallengeRepo challenges,
                       MfaBackupCodeRepo backupCodes, ReportRepo reports, AuditLogRepo auditLogs, SessionService sessionService,
                       AuthService authService, BankService bank, NotificationService notifications, StorageService storage,
                       MailService mail, AuditService audit, PasswordEncoder encoder, JwtAuthFilter jwtFilter, AppProperties props,
                       JdbcTemplate jdbc, Clock clock) {
        this.users = users;
        this.preferences = preferences;
        this.sessions = sessions;
        this.challenges = challenges;
        this.backupCodes = backupCodes;
        this.reports = reports;
        this.auditLogs = auditLogs;
        this.sessionService = sessionService;
        this.authService = authService;
        this.bank = bank;
        this.notifications = notifications;
        this.storage = storage;
        this.mail = mail;
        this.audit = audit;
        this.encoder = encoder;
        this.jwtFilter = jwtFilter;
        this.props = props;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    User user(String id) {
        return users.findById(id).orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
    }

    public static Map<String, Object> view(User u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("fullName", u.getFullName());
        m.put("email", u.getEmail());
        m.put("emailVerified", u.isEmailVerified());
        m.put("phone", u.getPhone());
        m.put("dateOfBirth", u.getDateOfBirth() == null ? null : u.getDateOfBirth().toString());
        m.put("gender", u.getGender());
        m.put("address", u.getAddress());
        m.put("avatarUrl", u.getAvatarUrl());
        m.put("currency", u.getCurrency());
        m.put("language", u.getLanguage());
        m.put("role", u.getRole());
        m.put("status", u.getStatus());
        m.put("twoFactorEnabled", u.isTwoFactorEnabled());
        m.put("createdAt", u.getCreatedAt());
        return m;
    }

    // ---------- USER-01 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> me(String userId) {
        User u = user(userId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("user", view(u));
        m.put("hasBankConnection", bank.hasConnection(userId));
        m.put("unreadNotifications", notifications.unreadCount(userId));
        m.put("needsReconnect", bank.needsReconnect(userId));
        return m;
    }

    // ---------- USER-02 ----------
    @Transactional
    public Map<String, Object> updateProfile(String userId, Map<String, Object> raw) {
        User u = user(userId);
        Checks c = new Checks();
        for (String key : raw.keySet()) {
            if (PROFILE_READ_ONLY.contains(key)) {
                c.add(key, "FIELD_READ_ONLY", Lang.t("Không được sửa trường " + key, key + " is read-only"));
            } else if (!PROFILE_EDITABLE.contains(key)) {
                c.add(key, "FIELD_READ_ONLY", Lang.t("Trường " + key + " không hỗ trợ", "Unsupported field " + key));
            }
        }
        Body b = new Body(raw, c);
        if (b.has("fullName")) {
            String v = b.str("fullName");
            if (c.required("fullName", v)) {
                c.maxLength("fullName", v, 120);
                u.setFullName(v);
            }
        }
        if (b.has("phone")) {
            String v = b.str("phone");
            if (v != null && !Checks.PHONE_VN.matcher(v.replace(" ", "")).matches()) {
                c.invalid("phone", "Số điện thoại chưa đúng định dạng", "Invalid phone number");
            } else {
                u.setPhone(v == null ? null : v.replace(" ", ""));
            }
        }
        if (b.has("dateOfBirth")) {
            LocalDate d = b.date("dateOfBirth");
            if (d != null && (d.isAfter(LocalDate.now(clock)) || d.isBefore(LocalDate.of(1900, 1, 1)))) {
                c.outOfRange("dateOfBirth", "Ngày sinh không hợp lệ", "Invalid date of birth");
            } else if (!c.has("dateOfBirth")) {
                u.setDateOfBirth(d);
            }
        }
        if (b.has("gender")) {
            String v = b.str("gender");
            if (v != null && !List.of("female", "male", "other").contains(v)) {
                c.outOfRange("gender", "Giới tính phải là female, male hoặc other", "gender must be female, male or other");
            } else {
                u.setGender(v);
            }
        }
        if (b.has("address")) {
            String v = b.str("address");
            c.maxLength("address", v, 300);
            u.setAddress(v);
        }
        if (b.has("language")) {
            String v = b.str("language");
            if (!List.of("vi", "en").contains(v)) {
                c.outOfRange("language", "Ngôn ngữ phải là vi hoặc en", "language must be vi or en");
            } else {
                u.setLanguage(v);
                preferences.findById(userId).ifPresent(p -> p.setLanguage(v));
            }
        }
        c.throwIfAny();
        u.setUpdatedAt(clock.instant());
        return Map.of("user", view(u));
    }

    // ---------- USER-03 ----------
    @Transactional
    public Map<String, Object> avatar(String userId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ApiException.field("file", "REQUIRED", Lang.t("Vui lòng chọn ảnh", "file is required"));
        }
        if (file.getSize() > AVATAR_MAX) {
            throw new ApiException(ErrorCode.PAYLOAD_TOO_LARGE, Lang.t("Ảnh tối đa 2 MB", "Image must be ≤ 2 MB"));
        }
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new ApiException(ErrorCode.BAD_REQUEST);
        }
        String ext;
        if (bytes.length > 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            ext = "jpg";
        } else if (bytes.length > 8 && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
            ext = "png";
        } else {
            throw new ApiException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, Lang.t("Chỉ nhận ảnh JPG hoặc PNG", "Only JPG or PNG"));
        }
        User u = user(userId);
        deleteAvatarFile(u);
        String name = userId + "-" + Ids.token(6) + "." + ext;
        storage.save("avatars", name, bytes);
        u.setAvatarVersion(u.getAvatarVersion() + 1);
        u.setAvatarUrl(props.getPublicBaseUrl() + "/files/avatars/" + name + "?v=" + u.getAvatarVersion());
        u.setUpdatedAt(clock.instant());
        return Map.of("avatarUrl", u.getAvatarUrl());
    }

    private void deleteAvatarFile(User u) {
        if (u.getAvatarUrl() != null && u.getAvatarUrl().contains("/files/avatars/")) {
            String name = u.getAvatarUrl().substring(u.getAvatarUrl().indexOf("/files/avatars/") + 15).replaceAll("\\?.*$", "");
            storage.delete("avatars/" + name);
        }
    }

    // ---------- USER-04 ----------
    public void deleteAccount(String userId, Map<String, Object> raw) {
        User u = user(userId);
        Checks c = new Checks();
        Body b = new Body(raw, c);
        String email = AuthService.normalizeEmail(b.str("email"));
        String password = b.str("password");
        Boolean confirm = b.bool("confirm");
        if (c.required("email", email) && !email.equals(u.getEmail())) {
            c.add("email", "MISMATCH", Lang.t("Email không khớp với tài khoản", "Email does not match"));
        }
        c.required("password", password);
        if (!Boolean.TRUE.equals(confirm)) {
            c.add("confirm", "REQUIRED", Lang.t("Bạn cần xác nhận xóa tài khoản", "confirm must be true"));
        }
        c.throwIfAny();
        if (!encoder.matches(password, u.getPasswordHash())) {
            throw new ApiException(ErrorCode.AUTH_INVALID_CREDENTIALS, Lang.t("Mật khẩu không đúng", "Incorrect password"));
        }
        bank.removeAllItems(userId);
        deleteAvatarFile(u);
        for (Report r : reports.findByUserId(userId)) {
            storage.delete(r.getStoragePath());
        }
        audit.info(userId, "user.deleted", "Người dùng xóa tài khoản");
        purge(userId);
        jwtFilter.evictAll();
    }

    void purge(String userId) {
        // Giữ nhật ký nhưng ẩn danh hóa (BACKEND_MODULES_AND_APIS §7)
        jdbc.update("update audit_logs set user_id = null, user_name = null, user_email = null where user_id = ?", userId);
        // Các bảng con có ON DELETE CASCADE theo users(id); xóa trước bảng có FK chéo để chắc chắn
        jdbc.update("delete from transactions where user_id = ?", userId);
        jdbc.update("delete from debt_payments where user_id = ?", userId);
        jdbc.update("delete from messages where user_id = ?", userId);
        jdbc.update("delete from users where id = ?", userId);
    }

    // ---------- SEC-01 ----------
    @Transactional
    public Map<String, Object> changePassword(String userId, String sessionId, Map<String, Object> raw) {
        User u = user(userId);
        Checks c = new Checks();
        Body b = new Body(raw, c);
        String current = b.str("currentPassword");
        String next = b.str("newPassword");
        String confirm = b.str("confirmPassword");
        c.required("currentPassword", current);
        c.password("newPassword", next);
        if (c.required("confirmPassword", confirm)) {
            c.match("confirmPassword", next, confirm);
        }
        c.throwIfAny();
        if (!encoder.matches(current, u.getPasswordHash())) {
            throw new ApiException(ErrorCode.AUTH_INVALID_CREDENTIALS, Lang.t("Mật khẩu hiện tại không đúng", "Current password is incorrect"));
        }
        u.setPasswordHash(encoder.encode(next));
        u.setPasswordChangedAt(clock.instant());
        u.setUpdatedAt(clock.instant());
        int revoked = sessionService.revokeOthers(userId, sessionId);
        audit.info(userId, "auth.password_changed", "Đổi mật khẩu");
        return Map.of("changed", true, "otherSessionsRevoked", revoked);
    }

    // ---------- SEC-02 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> security(String userId) {
        User u = user(userId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("twoFactorEnabled", u.isTwoFactorEnabled());
        m.put("method", u.isTwoFactorEnabled() ? u.getMfaMethod() : null);
        m.put("backupCodesRemaining", u.isTwoFactorEnabled() ? backupCodes.countByUserIdAndUsedAtIsNull(userId) : 0);
        m.put("passwordChangedAt", u.getPasswordChangedAt());
        m.put("activeSessions", sessions.active(userId, clock.instant()).size());
        return m;
    }

    // ---------- SEC-03 ----------
    @Transactional
    public Map<String, Object> enable2fa(String userId, Map<String, Object> raw) {
        User u = user(userId);
        String method = raw.get("method") == null ? null : raw.get("method").toString();
        if (!"totp".equals(method) && !"email".equals(method)) {
            throw ApiException.field("method", "OUT_OF_RANGE", Lang.t("method phải là totp hoặc email", "method must be totp or email"));
        }
        if (u.isTwoFactorEnabled()) {
            throw new ApiException(ErrorCode.CONFLICT, Lang.t("Xác thực 2 lớp đang bật. Hãy tắt trước khi đổi phương thức", "2FA already enabled"));
        }
        u.setPendingMfaMethod(method);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("method", method);
        if ("totp".equals(method)) {
            String secret = Totp.newSecret();
            u.setPendingTotpSecret(secret);
            String uri = Totp.otpauthUri("Finwise", u.getEmail(), secret);
            out.put("secret", secret);
            out.put("otpauthUri", uri);
            out.put("qrCodeDataUrl", Totp.qrDataUrl(uri));
        } else {
            Instant now = clock.instant();
            MfaChallenge ch = new MfaChallenge();
            ch.setUserId(userId);
            ch.setPurpose(MfaChallenge.ENABLE);
            ch.setMethod("email");
            ch.setExpiresAt(now.plus(Duration.ofMinutes(10)));
            ch.setCreatedAt(now);
            authService.sendCode(ch, u.getEmail());
            challenges.save(ch);
            out.put("resendAfterSeconds", 60);
        }
        return out;
    }

    // ---------- SEC-04 ----------
    @Transactional(noRollbackFor = ApiException.class)
    public Map<String, Object> confirm2fa(String userId, Map<String, Object> raw) {
        User u = user(userId);
        String code = raw.get("code") == null ? "" : raw.get("code").toString().trim();
        String method = u.getPendingMfaMethod();
        if (method == null) {
            throw new ApiException(ErrorCode.CONFLICT, Lang.t("Hãy bắt đầu bật xác thực 2 lớp trước", "Start enabling 2FA first"));
        }
        boolean ok;
        Instant now = clock.instant();
        if ("totp".equals(method)) {
            ok = Totp.verify(u.getPendingTotpSecret(), code, now.getEpochSecond());
        } else {
            MfaChallenge ch = challenges.findFirstByUserIdAndPurposeAndUsedAtIsNullOrderByCreatedAtDesc(userId, MfaChallenge.ENABLE).orElse(null);
            ok = ch != null && ch.getCodeExpiresAt() != null && ch.getCodeExpiresAt().isAfter(now)
                    && Ids.sha256(userId + ":" + code).equals(ch.getCodeHash()) && ch.getAttempts() < 5;
            if (ch != null) {
                if (ok) {
                    ch.setUsedAt(now);
                } else {
                    ch.setAttempts(ch.getAttempts() + 1);
                }
            }
        }
        if (!ok) {
            throw new ApiException(ErrorCode.MFA_CODE_INVALID, null,
                    List.of(Checks.detail("code", "MFA_CODE_INVALID", ErrorCode.MFA_CODE_INVALID.message())));
        }
        u.setTwoFactorEnabled(true);
        u.setMfaMethod(method);
        u.setTotpSecret("totp".equals(method) ? u.getPendingTotpSecret() : null);
        u.setPendingMfaMethod(null);
        u.setPendingTotpSecret(null);
        u.setUpdatedAt(now);
        backupCodes.deleteAllForUser(userId);
        List<String> codes = new ArrayList<>();
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        for (int i = 0; i < 10; i++) {
            StringBuilder sb = new StringBuilder();
            for (int k = 0; k < 8; k++) {
                sb.append(alphabet.charAt(Ids.random().nextInt(alphabet.length())));
            }
            String plain = sb.toString();
            codes.add(plain.substring(0, 4) + "-" + plain.substring(4));
            MfaBackupCode b = new MfaBackupCode();
            b.setUserId(userId);
            b.setCodeHash(Ids.sha256(plain));
            backupCodes.save(b);
        }
        audit.info(userId, "auth.2fa_enabled", "Bật xác thực 2 lớp (" + method + ")");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("twoFactorEnabled", true);
        out.put("method", method);
        out.put("backupCodes", codes);
        return out;
    }

    // ---------- SEC-05 ----------
    @Transactional
    public Map<String, Object> disable2fa(String userId, Map<String, Object> raw) {
        User u = user(userId);
        String password = raw.get("password") == null ? null : raw.get("password").toString();
        if (password == null || !encoder.matches(password, u.getPasswordHash())) {
            throw new ApiException(ErrorCode.AUTH_INVALID_CREDENTIALS, Lang.t("Mật khẩu không đúng", "Incorrect password"));
        }
        u.setTwoFactorEnabled(false);
        u.setMfaMethod(null);
        u.setTotpSecret(null);
        u.setPendingMfaMethod(null);
        u.setPendingTotpSecret(null);
        backupCodes.deleteAllForUser(userId);
        audit.info(userId, "auth.2fa_disabled", "Tắt xác thực 2 lớp");
        return Map.of("twoFactorEnabled", false);
    }

    // ---------- SEC-06 ----------
    @Transactional(readOnly = true)
    public List<Map<String, Object>> sessions(String userId, String currentSessionId) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (UserSession s : sessions.active(userId, clock.instant())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("device", s.getDevice());
            m.put("browser", s.getBrowser());
            m.put("ip", s.getIp());
            m.put("location", s.getLocation());
            m.put("createdAt", s.getCreatedAt());
            m.put("lastActiveAt", s.getLastActiveAt());
            m.put("current", s.getId().equals(currentSessionId));
            out.add(m);
        }
        out.sort((a, b) -> Boolean.compare((Boolean) b.get("current"), (Boolean) a.get("current")));
        return out;
    }

    // ---------- SEC-07 ----------
    @Transactional
    public void revokeSession(String userId, String currentSessionId, String sessionId) {
        UserSession s = sessions.findById(sessionId).filter(x -> x.getUserId().equals(userId) && x.active(clock.instant()))
                .orElseThrow(ApiException::notFound);
        if (s.getId().equals(currentSessionId)) {
            throw ApiException.field("sessionId", "OUT_OF_RANGE", Lang.t("Không thể kết thúc phiên hiện tại; hãy dùng Đăng xuất",
                    "Use logout to end the current session"));
        }
        sessionService.revoke(sessionId);
    }

    // ---------- SEC-08 ----------
    @Transactional
    public Map<String, Object> revokeOthers(String userId, String currentSessionId) {
        return Map.of("revoked", sessionService.revokeOthers(userId, currentSessionId));
    }

    // ---------- SET-01 ----------
    @Transactional
    public Map<String, Object> preferences(String userId) {
        UserPreference p = preferences.findById(userId).orElseGet(() -> {
            UserPreference np = new UserPreference();
            np.setUserId(userId);
            return preferences.save(np);
        });
        return prefView(p);
    }

    static Map<String, Object> prefView(UserPreference p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("theme", p.getTheme());
        m.put("language", p.getLanguage());
        m.put("notifyInApp", p.isNotifyInApp());
        m.put("notifyEmail", p.isNotifyEmail());
        m.put("syncFrequency", p.getSyncFrequency());
        return m;
    }

    // ---------- SET-02 ----------
    @Transactional
    public Map<String, Object> updatePreferences(String userId, Map<String, Object> raw) {
        preferences(userId);
        UserPreference p = preferences.findById(userId).orElseThrow();
        Checks c = new Checks();
        Body b = new Body(raw, c);
        if (b.has("theme")) {
            String v = b.str("theme");
            if (!List.of("light", "dark").contains(v)) {
                c.outOfRange("theme", "theme phải là light hoặc dark", "theme must be light or dark");
            } else {
                p.setTheme(v);
            }
        }
        if (b.has("language")) {
            String v = b.str("language");
            if (!List.of("vi", "en").contains(v)) {
                c.outOfRange("language", "language phải là vi hoặc en", "language must be vi or en");
            } else {
                p.setLanguage(v);
                users.findById(userId).ifPresent(u -> u.setLanguage(v));
            }
        }
        if (b.has("notifyInApp")) {
            Boolean v = b.bool("notifyInApp");
            if (v == null) {
                c.outOfRange("notifyInApp", "notifyInApp phải là true/false", "notifyInApp must be boolean");
            } else {
                p.setNotifyInApp(v);
            }
        }
        if (b.has("notifyEmail")) {
            Boolean v = b.bool("notifyEmail");
            if (v == null) {
                c.outOfRange("notifyEmail", "notifyEmail phải là true/false", "notifyEmail must be boolean");
            } else {
                p.setNotifyEmail(v);
            }
        }
        if (b.has("syncFrequency")) {
            String v = b.str("syncFrequency");
            if (!List.of("1h", "6h", "12h", "24h").contains(v)) {
                c.outOfRange("syncFrequency", "syncFrequency phải là 1h, 6h, 12h hoặc 24h", "syncFrequency must be 1h, 6h, 12h or 24h");
            } else {
                p.setSyncFrequency(v);
            }
        }
        c.throwIfAny();
        return prefView(p);
    }

    @SuppressWarnings("unused")
    private void unused() {
        mail.getClass();
    }
}
