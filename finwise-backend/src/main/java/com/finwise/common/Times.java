package com.finwise.common;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Múi giờ nghiệp vụ Asia/Ho_Chi_Minh; lưu trữ dùng UTC. */
public final class Times {

    public static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    public static final DateTimeFormatter VN_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private Times() {
    }

    public static OffsetDateTime vn(Instant instant) {
        return instant == null ? null : instant.atZone(VN).toOffsetDateTime();
    }

    public static LocalDate date(Instant instant) {
        return instant.atZone(VN).toLocalDate();
    }

    public static LocalDate today(Clock clock) {
        return LocalDate.now(clock.withZone(VN));
    }

    public static YearMonth thisMonth(Clock clock) {
        return YearMonth.now(clock.withZone(VN));
    }

    public static Instant startOf(LocalDate date) {
        return date.atStartOfDay(VN).toInstant();
    }

    public static String vnDate(LocalDate d) {
        return d == null ? null : d.format(VN_DATE);
    }

    public static LocalDate parseDate(String field, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (RuntimeException e) {
            throw ApiException.field(field, "INVALID_FORMAT", Lang.t("Ngày phải có dạng YYYY-MM-DD", "Date must be YYYY-MM-DD"));
        }
    }

    public static YearMonth parseMonth(String field, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return YearMonth.parse(value.trim());
        } catch (RuntimeException e) {
            throw ApiException.field(field, "INVALID_FORMAT", Lang.t("Tháng phải có dạng YYYY-MM", "Month must be YYYY-MM"));
        }
    }

    public static Instant parseInstant(String field, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value.trim()).toInstant();
        } catch (RuntimeException e) {
            try {
                return LocalDate.parse(value.trim()).atStartOfDay(VN).toInstant();
            } catch (RuntimeException e2) {
                throw ApiException.field(field, "INVALID_FORMAT", Lang.t("Thời điểm phải theo ISO 8601", "Must be ISO 8601"));
            }
        }
    }

    /** Ngày trong tháng, kẹp vào độ dài tháng (ngày 31 → 30/2…). */
    public static LocalDate dayOf(YearMonth ym, int day) {
        return ym.atDay(Math.min(Math.max(1, day), ym.lengthOfMonth()));
    }
}
