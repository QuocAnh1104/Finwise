package com.finwise.service;

import com.finwise.common.ApiException;
import com.finwise.common.Checks;
import com.finwise.common.ErrorCode;
import com.finwise.common.Ids;
import com.finwise.common.Lang;
import com.finwise.common.RateLimiter;
import com.finwise.config.AppProperties;
import com.finwise.entity.EmailToken;
import com.finwise.entity.MfaChallenge;
import com.finwise.entity.User;
import com.finwise.entity.UserPreference;
import com.finwise.repo.BankConnectionRepo;
import com.finwise.repo.EmailTokenRepo;
import com.finwise.repo.MfaBackupCodeRepo;
import com.finwise.repo.MfaChallengeRepo;
import com.finwise.repo.UserPreferenceRepo;
import com.finwise.repo.UserRepo;
import com.finwise.security.Totp;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** M1 — AuthService: đăng ký, xác thực email, đăng nhập (kèm 2FA), làm mới phiên, quên / đặt lại mật khẩu. */
@Service
public class AuthService {

    private static final Duration VERIFY_TTL = Duration.ofHours(24);
    private static final Duration RESET_TTL = Duration.ofMinutes(30);
    private static final Duration MFA_TTL = Duration.ofMinutes(5);
    private static final int MFA_RESEND_SECONDS = 60;
    private static final int MFA_MAX_ATTEMPTS = 5;
    private static final Duration MFA_LOCK = Duration.ofMinutes(15);
    /** Băm giả để so mật khẩu khi email không tồn tại (thời gian phản hồi gần bằng nhau). */
    private volatile String dummyHash;

    public record LoginResult(Map<String, Object> payload, SessionService.Issued issued) {
    }

    private final UserRepo users;
    private final UserPreferenceRepo preferences;
    private final EmailTokenRepo emailTokens;
    private final MfaChallengeRepo challenges;
    private final MfaBackupCodeRepo backupCodes;
    private final BankConnectionRepo connections;
    private final PasswordEncoder encoder;
    private final SessionService sessions;
    private final MailService mail;
    private final RateLimiter rateLimiter;
    private final AuditService audit;
    private final AppProperties props;
    private final Clock clock;

    public AuthService(UserRepo users, UserPreferenceRepo preferences, EmailTokenRepo emailTokens, MfaChallengeRepo challenges,
                       MfaBackupCodeRepo backupCodes, BankConnectionRepo connections, PasswordEncoder encoder,
                       SessionService sessions, MailService mail, RateLimiter rateLimiter, AuditService audit,
                       AppProperties props, Clock clock) {
        this.users = users;
        this.preferences = preferences;
        this.emailTokens = emailTokens;
        this.challenges = challenges;
        this.backupCodes = backupCodes;
        this.connections = connections;
        this.encoder = encoder;
        this.sessions = sessions;
        this.mail = mail;
        this.rateLimiter = rateLimiter;
        this.audit = audit;
        this.props = props;
        this.clock = clock;
    }

    private String dummyHash() {
        if (dummyHash == null) {
            dummyHash = encoder.encode(Ids.token(16));
        }
        return dummyHash;
    }

    public static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    /** Tạo người dùng + tùy chọn mặc định (dùng chung cho đăng ký, admin seeder, dữ liệu mẫu). */
    @Transactional
    public User createUser(String fullName, String email, String rawPassword, boolean verified, String role) {
        Instant now = clock.instant();
        User u = new User();
        u.setFullName(fullName.trim());
        u.setEmail(normalizeEmail(email));
        u.setEmailVerified(verified);
        u.setPasswordHash(encoder.encode(rawPassword));
        u.setRole(role);
        u.setStatus("active");
        u.setPasswordChangedAt(now);
        u.setCreatedAt(now);
        u.setUpdatedAt(now);
        users.save(u);
        UserPreference p = new UserPreference();
        p.setUserId(u.getId());
        preferences.save(p);
        return u;
    }

    // ---------- AUTH-01 ----------
    @Transactional
    public Map<String, Object> register(Map<String, Object> body, String ip) {
        rateLimiter.check("register:" + ip, 10, Duration.ofHours(1));
        String fullName = str(body.get("fullName"));
        String email = normalizeEmail(str(body.get("email")));
        String password = str(body.get("password"));
        String confirm = str(body.get("confirmPassword"));
        Checks c = new Checks();
        if (c.required("fullName", fullName)) {
            c.maxLength("fullName", fullName.trim(), 120);
        }
        if (c.required("email", email)) {
            c.email("email", email);
        }
        c.password("password", password);
        if (c.required("confirmPassword", confirm)) {
            c.match("confirmPassword", password, confirm);
        }
        if (!Boolean.TRUE.equals(body.get("acceptTerms"))) {
            c.add("acceptTerms", "REQUIRED", Lang.t("Bạn cần đồng ý với điều khoản sử dụng", "You must accept the terms"));
        }
        c.throwIfAny();
        if (users.existsByEmail(email)) {
            throw new ApiException(ErrorCode.EMAIL_ALREADY_EXISTS, null,
                    List.of(Checks.detail("email", "EMAIL_ALREADY_EXISTS", ErrorCode.EMAIL_ALREADY_EXISTS.message())));
        }
        User u = createUser(fullName, email, password, false, "user");
        sendVerification(u);
        audit.info(u.getId(), "auth.register", "Đăng ký tài khoản");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("userId", u.getId());
        out.put("email", u.getEmail());
        out.put("emailVerificationRequired", true);
        return out;
    }

    private void sendVerification(User u) {
        String token = Ids.token(32);
        Instant now = clock.instant();
        // Không vô hiệu hóa link xác thực cũ khi gửi lại: link nào cũng chứng minh quyền sở hữu email,
        // người dùng thường mở nhầm email cũ. Link vẫn chỉ dùng một lần và hết hạn sau 24 giờ.
        EmailToken t = new EmailToken();
        t.setUserId(u.getId());
        t.setPurpose(EmailToken.VERIFY);
        t.setTokenHash(Ids.sha256(token));
        t.setExpiresAt(now.plus(VERIFY_TTL));
        t.setCreatedAt(now);
        emailTokens.save(t);
        mail.verifyEmail(u.getEmail(), u.getFullName(), props.getFrontendUrl() + "/verify-email?token=" + enc(token));
    }

    // ---------- AUTH-02 ----------
    @Transactional
    public Map<String, Object> verifyEmail(String token) {
        EmailToken t = validToken(token, EmailToken.VERIFY);
        User u = users.findById(t.getUserId()).orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID));
        t.setUsedAt(clock.instant());
        u.setEmailVerified(true);
        u.setUpdatedAt(clock.instant());
        return Map.of("verified", true);
    }

    // ---------- AUTH-03 ----------
    @Transactional
    public Map<String, Object> resendVerification(String email) {
        String e = normalizeEmail(email);
        if (e == null || e.isBlank()) {
            throw ApiException.field("email", "REQUIRED", Lang.t("Vui lòng nhập email", "email is required"));
        }
        rateLimiter.check("resend-verify:" + e, 3, Duration.ofHours(1));
        users.findByEmail(e).filter(u -> !u.isEmailVerified()).ifPresent(this::sendVerification);
        return Map.of("sent", true);
    }

    // ---------- AUTH-04 ----------
    @Transactional(noRollbackFor = ApiException.class)
    public LoginResult login(Map<String, Object> body, HttpServletRequest request) {
        String email = normalizeEmail(str(body.get("email")));
        String password = str(body.get("password"));
        boolean rememberMe = Boolean.TRUE.equals(body.get("rememberMe"));
        Checks c = new Checks();
        c.required("email", email);
        c.required("password", password);
        c.throwIfAny();

        String ip = AuditService.clientIp(request);
        String key = "login:" + ip + ":" + email;
        if (rateLimiter.exceeded(key, 10)) {
            throw ApiException.rateLimited(rateLimiter.retryAfterSeconds(key));
        }
        User user = users.findByEmail(email).orElse(null);
        boolean ok = encoder.matches(password, user == null ? dummyHash() : user.getPasswordHash());
        if (user == null || !ok) {
            rateLimiter.increment(key, Duration.ofMinutes(15));
            audit.warn(user == null ? null : user.getId(), "auth.login_failed", "Đăng nhập thất bại", Map.of("email", email));
            throw new ApiException(ErrorCode.AUTH_INVALID_CREDENTIALS);
        }
        ensureActive(user);
        if (!user.isEmailVerified()) {
            throw new ApiException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        rateLimiter.reset(key);
        if (user.isTwoFactorEnabled()) {
            return new LoginResult(startMfa(user, rememberMe), null);
        }
        audit.info(user.getId(), "auth.login", "Đăng nhập thành công");
        return complete(user, rememberMe, request);
    }

    private void ensureActive(User user) {
        if (!"active".equals(user.getStatus())) {
            throw new ApiException(ErrorCode.ACCOUNT_LOCKED);
        }
        Instant now = clock.instant();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            long retry = Duration.between(now, user.getLockedUntil()).toSeconds() + 1;
            throw new ApiException(ErrorCode.ACCOUNT_LOCKED,
                    Lang.t("Tài khoản bị khóa tạm thời do nhập sai mã nhiều lần", "Account temporarily locked"),
                    List.of(new LinkedHashMap<>(Map.of("retryAfter", retry))));
        }
    }

    private LoginResult complete(User user, boolean rememberMe, HttpServletRequest request) {
        SessionService.Issued issued = sessions.create(user, rememberMe, request);
        Map<String, Object> userView = new LinkedHashMap<>();
        userView.put("id", user.getId());
        userView.put("fullName", user.getFullName());
        userView.put("role", user.getRole());
        userView.put("hasBankConnection", !connections.connected(user.getId()).isEmpty());
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("mfaRequired", false);
        payload.put("accessToken", issued.accessToken());
        payload.put("expiresIn", issued.expiresIn());
        payload.put("user", userView);
        return new LoginResult(payload, issued);
    }

    private Map<String, Object> startMfa(User user, boolean rememberMe) {
        Instant now = clock.instant();
        String token = "mfa_" + Ids.token(24);
        MfaChallenge ch = new MfaChallenge();
        ch.setUserId(user.getId());
        ch.setPurpose(MfaChallenge.LOGIN);
        ch.setTokenHash(Ids.sha256(token));
        ch.setMethod(user.getMfaMethod() == null ? "email" : user.getMfaMethod());
        ch.setRememberMe(rememberMe);
        ch.setExpiresAt(now.plus(MFA_TTL));
        ch.setCreatedAt(now);
        if ("email".equals(ch.getMethod())) {
            sendCode(ch, user.getEmail());
        }
        challenges.save(ch);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("mfaRequired", true);
        out.put("mfaToken", token);
        out.put("method", ch.getMethod());
        out.put("resendAfterSeconds", "email".equals(ch.getMethod()) ? MFA_RESEND_SECONDS : 0);
        out.put("maskedEmail", maskEmail(user.getEmail()));
        return out;
    }

    /** Sinh mã 6 số mới cho thử thách (email) và gửi đi. */
    void sendCode(MfaChallenge ch, String email) {
        String code = Ids.digits(6);
        Instant now = clock.instant();
        ch.setCodeHash(Ids.sha256(ch.getUserId() + ":" + code));
        ch.setCodeExpiresAt(now.plus(MFA_TTL));
        ch.setLastSentAt(now);
        mail.mfaCode(email, code);
    }

    // ---------- AUTH-05 ----------
    @Transactional(noRollbackFor = ApiException.class)
    public LoginResult verifyMfa(String mfaToken, String code, HttpServletRequest request) {
        MfaChallenge ch = loginChallenge(mfaToken);
        User user = users.findById(ch.getUserId()).orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID));
        ensureActive(user);
        Instant now = clock.instant();
        String input = code == null ? "" : code.trim();
        boolean ok = switch (ch.getMethod()) {
            case "totp" -> Totp.verify(user.getTotpSecret(), input, now.getEpochSecond());
            default -> ch.getCodeHash() != null && ch.getCodeExpiresAt() != null && ch.getCodeExpiresAt().isAfter(now)
                    && ch.getCodeHash().equals(Ids.sha256(user.getId() + ":" + input));
        };
        if (!ok) {
            ok = useBackupCode(user.getId(), input);
        }
        if (!ok) {
            ch.setAttempts(ch.getAttempts() + 1);
            if (ch.getAttempts() >= MFA_MAX_ATTEMPTS) {
                ch.setUsedAt(now);
                user.setLockedUntil(now.plus(MFA_LOCK));
                audit.warn(user.getId(), "auth.login_failed", "Khóa tạm 15 phút do nhập sai mã 2FA 5 lần", null);
                throw new ApiException(ErrorCode.ACCOUNT_LOCKED,
                        Lang.t("Bạn đã nhập sai 5 lần. Tài khoản bị khóa 15 phút", "Too many wrong codes. Locked for 15 minutes"),
                        List.of(new LinkedHashMap<>(Map.of("retryAfter", MFA_LOCK.toSeconds()))));
            }
            Map<String, Object> d = Checks.detail("code", "MFA_CODE_INVALID", ErrorCode.MFA_CODE_INVALID.message());
            d.put("remainingAttempts", MFA_MAX_ATTEMPTS - ch.getAttempts());
            throw new ApiException(ErrorCode.MFA_CODE_INVALID, null, List.of(d));
        }
        ch.setUsedAt(now);
        audit.info(user.getId(), "auth.login", "Đăng nhập thành công (2FA)");
        return complete(user, ch.isRememberMe(), request);
    }

    /** Mã dự phòng 8 ký tự (có thể có dấu gạch), dùng một lần. */
    boolean useBackupCode(String userId, String input) {
        String normalized = input.replace("-", "").replace(" ", "").toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z0-9]{8}")) {
            return false;
        }
        return backupCodes.findFirstByUserIdAndCodeHashAndUsedAtIsNull(userId, Ids.sha256(normalized))
                .map(b -> {
                    b.setUsedAt(clock.instant());
                    return true;
                }).orElse(false);
    }

    private MfaChallenge loginChallenge(String mfaToken) {
        if (mfaToken == null || mfaToken.isBlank()) {
            throw new ApiException(ErrorCode.TOKEN_INVALID);
        }
        MfaChallenge ch = challenges.findByTokenHash(Ids.sha256(mfaToken)).orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID));
        if (!MfaChallenge.LOGIN.equals(ch.getPurpose()) || ch.getUsedAt() != null || ch.getExpiresAt().isBefore(clock.instant())) {
            throw new ApiException(ErrorCode.TOKEN_INVALID);
        }
        return ch;
    }

    // ---------- AUTH-06 ----------
    @Transactional
    public Map<String, Object> resendMfa(String mfaToken) {
        MfaChallenge ch = loginChallenge(mfaToken);
        if (!"email".equals(ch.getMethod())) {
            throw new ApiException(ErrorCode.BAD_REQUEST, Lang.t("Chỉ gửi lại được mã qua email", "Only email codes can be resent"));
        }
        Instant now = clock.instant();
        if (ch.getLastSentAt() != null && ch.getLastSentAt().plusSeconds(MFA_RESEND_SECONDS).isAfter(now)) {
            throw ApiException.rateLimited(Duration.between(now, ch.getLastSentAt().plusSeconds(MFA_RESEND_SECONDS)).toSeconds() + 1);
        }
        User user = users.findById(ch.getUserId()).orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID));
        sendCode(ch, user.getEmail());
        ch.setExpiresAt(now.plus(MFA_TTL));
        return Map.of("resendAfterSeconds", MFA_RESEND_SECONDS);
    }

    // ---------- AUTH-07 ----------
    @Transactional(noRollbackFor = ApiException.class)
    public SessionService.Issued refresh(String refreshToken) {
        return sessions.rotate(refreshToken, id -> users.findById(id).orElse(null));
    }

    // ---------- AUTH-09 ----------
    @Transactional
    public Map<String, Object> forgotPassword(String email) {
        String e = normalizeEmail(email);
        Checks c = new Checks();
        if (c.required("email", e)) {
            c.email("email", e);
        }
        c.throwIfAny();
        rateLimiter.check("forgot:" + e, 3, Duration.ofHours(1));
        users.findByEmail(e).ifPresent(u -> {
            Instant now = clock.instant();
            emailTokens.invalidateAll(u.getId(), EmailToken.RESET, now);
            String token = Ids.token(32);
            EmailToken t = new EmailToken();
            t.setUserId(u.getId());
            t.setPurpose(EmailToken.RESET);
            t.setTokenHash(Ids.sha256(token));
            t.setExpiresAt(now.plus(RESET_TTL));
            t.setCreatedAt(now);
            emailTokens.save(t);
            mail.resetPassword(u.getEmail(), u.getFullName(), props.getFrontendUrl() + "/reset-password?token=" + enc(token));
        });
        return Map.of("sent", true);
    }

    // ---------- AUTH-10 ----------
    @Transactional
    public Map<String, Object> resetPassword(Map<String, Object> body) {
        String token = str(body.get("token"));
        String password = str(body.get("newPassword"));
        String confirm = str(body.get("confirmPassword"));
        Checks c = new Checks();
        c.required("token", token);
        c.password("newPassword", password);
        if (c.required("confirmPassword", confirm)) {
            c.match("confirmPassword", password, confirm);
        }
        c.throwIfAny();
        EmailToken t = validToken(token, EmailToken.RESET);
        User u = users.findById(t.getUserId()).orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID));
        Instant now = clock.instant();
        t.setUsedAt(now);
        u.setPasswordHash(encoder.encode(password));
        u.setPasswordChangedAt(now);
        u.setEmailVerified(true);
        u.setUpdatedAt(now);
        sessions.revokeAll(u.getId());
        audit.info(u.getId(), "auth.password_reset", "Đặt lại mật khẩu qua email");
        return Map.of("reset", true);
    }

    private EmailToken validToken(String token, String purpose) {
        if (token == null || token.isBlank()) {
            throw new ApiException(ErrorCode.TOKEN_INVALID);
        }
        EmailToken t = emailTokens.findByTokenHashAndPurpose(Ids.sha256(token.trim()), purpose)
                .orElseThrow(() -> new ApiException(ErrorCode.TOKEN_INVALID));
        if (t.getUsedAt() != null || t.getExpiresAt().isBefore(clock.instant())) {
            throw new ApiException(ErrorCode.TOKEN_INVALID);
        }
        return t;
    }

    public static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "****" + email.substring(Math.max(at, 0));
        }
        return email.charAt(0) + "****" + email.substring(at);
    }

    static String str(Object o) {
        return o == null ? null : o.toString();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
