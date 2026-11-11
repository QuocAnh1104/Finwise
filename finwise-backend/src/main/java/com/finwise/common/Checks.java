package com.finwise.common;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Gom lỗi theo trường rồi ném một lần ({@code 422 VALIDATION_ERROR} với {@code details[]}).
 * Mã chi tiết: REQUIRED, INVALID_FORMAT, TOO_SHORT, TOO_LONG, OUT_OF_RANGE, WEAK_PASSWORD, MISMATCH, FIELD_READ_ONLY.
 */
public final class Checks {

    public static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    public static final Pattern PHONE_VN = Pattern.compile("^(0|\\+84)\\d{9,10}$");

    private final List<Map<String, Object>> details = new ArrayList<>();

    public static Map<String, Object> detail(String field, String code, String message) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("field", field);
        d.put("code", code);
        d.put("message", message);
        return d;
    }

    public Checks add(String field, String code, String message) {
        if (!has(field)) {
            details.add(detail(field, code, message));
        }
        return this;
    }

    public boolean has(String field) {
        return details.stream().anyMatch(d -> field.equals(d.get("field")));
    }

    public boolean required(String field, Object value) {
        boolean missing = value == null || (value instanceof String s && s.isBlank())
                || (value instanceof Collection<?> c && c.isEmpty());
        if (missing) {
            add(field, "REQUIRED", Lang.t("Vui lòng nhập " + label(field), field + " is required"));
        }
        return !missing;
    }

    public void maxLength(String field, String value, int max) {
        if (value != null && value.length() > max) {
            add(field, "TOO_LONG", Lang.t(cap(label(field)) + " tối đa " + max + " ký tự",
                    field + " must be at most " + max + " characters"));
        }
    }

    public void email(String field, String value) {
        if (value != null && !value.isBlank() && !EMAIL.matcher(value.trim()).matches()) {
            add(field, "INVALID_FORMAT", Lang.t("Email chưa đúng định dạng", "Invalid email format"));
        }
    }

    public void range(String field, Number value, double min, double max) {
        if (value != null && (value.doubleValue() < min || value.doubleValue() > max)) {
            add(field, "OUT_OF_RANGE", Lang.t(cap(label(field)) + " phải trong khoảng " + fmt(min) + "–" + fmt(max),
                    field + " must be between " + fmt(min) + " and " + fmt(max)));
        }
    }

    public void outOfRange(String field, String messageVi, String messageEn) {
        add(field, "OUT_OF_RANGE", Lang.t(messageVi, messageEn));
    }

    public void invalid(String field, String messageVi, String messageEn) {
        add(field, "INVALID_FORMAT", Lang.t(messageVi, messageEn));
    }

    /** Mật khẩu: ≥ 8 ký tự, có chữ hoa, có số, có ký tự đặc biệt (API_CONTRACT §3). */
    public void password(String field, String value) {
        if (value == null || value.isEmpty()) {
            required(field, value);
            return;
        }
        if (!strongPassword(value)) {
            add(field, "WEAK_PASSWORD", Lang.t("Mật khẩu cần tối thiểu 8 ký tự, có chữ hoa, số và ký tự đặc biệt",
                    "Password needs at least 8 characters, an uppercase letter, a digit and a special character"));
        }
    }

    public static boolean strongPassword(String v) {
        return v.length() >= 8 && v.length() <= 128 && v.chars().anyMatch(Character::isUpperCase)
                && v.chars().anyMatch(Character::isDigit) && v.chars().anyMatch(c -> !Character.isLetterOrDigit(c));
    }

    public void match(String field, String a, String b) {
        if (a != null && !a.equals(b)) {
            add(field, "MISMATCH", Lang.t("Mật khẩu xác nhận không khớp", "Passwords do not match"));
        }
    }

    public void throwIfAny() {
        if (!details.isEmpty()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, null, details);
        }
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("fullName", "họ tên"), Map.entry("email", "email"), Map.entry("password", "mật khẩu"),
            Map.entry("newPassword", "mật khẩu mới"), Map.entry("confirmPassword", "mật khẩu xác nhận"),
            Map.entry("currentPassword", "mật khẩu hiện tại"), Map.entry("acceptTerms", "đồng ý điều khoản"),
            Map.entry("name", "tên khoản nợ"), Map.entry("type", "loại"), Map.entry("lender", "bên cho vay"),
            Map.entry("principal", "số tiền vay"), Map.entry("paidAmount", "số tiền đã trả"),
            Map.entry("interestRate", "lãi suất"), Map.entry("amount", "số tiền"), Map.entry("date", "ngày"),
            Map.entry("content", "nội dung"), Map.entry("title", "tiêu đề"), Map.entry("code", "mã xác thực"),
            Map.entry("phone", "số điện thoại"), Map.entry("monthlyPayment", "số tiền trả hằng tháng"),
            Map.entry("termMonths", "kỳ hạn"), Map.entry("paymentDay", "ngày trả hằng tháng"),
            Map.entry("note", "ghi chú"), Map.entry("status", "trạng thái"), Map.entry("reason", "lý do"),
            Map.entry("token", "mã xác thực"), Map.entry("startDate", "ngày bắt đầu"));

    private static String label(String field) {
        return LABELS.getOrDefault(field, field);
    }
}
