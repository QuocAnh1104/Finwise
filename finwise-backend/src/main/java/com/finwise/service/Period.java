package com.finwise.service;

import com.finwise.common.ApiException;
import com.finwise.common.Lang;
import com.finwise.common.Times;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Kỳ phân tích: week | month | quarter | year | custom (API_CONTRACT AN-01). */
public record Period(String type, LocalDate from, LocalDate to, String label) {

    private static final DateTimeFormatter DM = DateTimeFormatter.ofPattern("dd/MM");

    public static Period resolve(String type, YearMonth month, LocalDate dateFrom, LocalDate dateTo, LocalDate today) {
        String t = type == null || type.isBlank() ? "month" : type;
        LocalDate ref = month == null ? today : (month.equals(YearMonth.from(today)) ? today : month.atEndOfMonth());
        return switch (t) {
            case "week" -> week(ref.with(DayOfWeek.MONDAY));
            case "month" -> month(month == null ? YearMonth.from(today) : month);
            case "quarter" -> quarter(ref);
            case "year" -> year(ref.getYear());
            case "custom" -> {
                if (dateFrom == null || dateTo == null) {
                    throw ApiException.field(dateFrom == null ? "dateFrom" : "dateTo", "REQUIRED",
                            Lang.t("Kỳ tùy chỉnh cần dateFrom và dateTo", "custom period requires dateFrom and dateTo"));
                }
                if (dateFrom.isAfter(dateTo)) {
                    throw ApiException.field("dateFrom", "OUT_OF_RANGE", Lang.t("dateFrom phải trước dateTo", "dateFrom must be before dateTo"));
                }
                if (ChronoUnit.DAYS.between(dateFrom, dateTo) > 366 * 2) {
                    throw ApiException.field("dateTo", "OUT_OF_RANGE", Lang.t("Khoảng thời gian tối đa 2 năm", "Range too long"));
                }
                yield new Period("custom", dateFrom, dateTo, Times.vnDate(dateFrom) + " – " + Times.vnDate(dateTo));
            }
            default -> throw ApiException.field("period", "OUT_OF_RANGE",
                    Lang.t("period phải là week, month, quarter, year hoặc custom", "invalid period"));
        };
    }

    static Period week(LocalDate monday) {
        LocalDate sunday = monday.plusDays(6);
        return new Period("week", monday, sunday, "Tuần " + monday.format(DM) + " – " + sunday.format(DM));
    }

    public static Period month(YearMonth ym) {
        return new Period("month", ym.atDay(1), ym.atEndOfMonth(), "Tháng " + ym.getMonthValue() + "/" + ym.getYear());
    }

    static Period quarter(LocalDate ref) {
        int q = (ref.getMonthValue() - 1) / 3;
        LocalDate start = LocalDate.of(ref.getYear(), q * 3 + 1, 1);
        return new Period("quarter", start, start.plusMonths(3).minusDays(1), "Quý " + (q + 1) + "/" + ref.getYear());
    }

    static Period year(int y) {
        return new Period("year", LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31), "Năm " + y);
    }

    /** Kỳ liền trước cùng loại (tháng trước tính cả tháng dù ít ngày hơn). */
    public Period previous() {
        return switch (type) {
            case "week" -> week(from.minusDays(7));
            case "month" -> month(YearMonth.from(from).minusMonths(1));
            case "quarter" -> quarter(from.minusMonths(3));
            case "year" -> year(from.getYear() - 1);
            default -> {
                long days = ChronoUnit.DAYS.between(from, to) + 1;
                yield new Period("custom", from.minusDays(days), from.minusDays(1),
                        Times.vnDate(from.minusDays(days)) + " – " + Times.vnDate(from.minusDays(1)));
            }
        };
    }

    /** {@code n} kỳ gần nhất cùng loại, kết thúc ở kỳ này (cũ → mới). */
    public List<Period> trend(int n) {
        List<Period> list = new ArrayList<>();
        Period p = this;
        for (int i = 0; i < n; i++) {
            list.add(0, p);
            p = p.previous();
        }
        return list;
    }

    public String shortLabel() {
        return switch (type) {
            case "week", "custom" -> from.format(DM);
            case "month" -> "T" + from.getMonthValue();
            case "quarter" -> "Q" + ((from.getMonthValue() - 1) / 3 + 1) + "/" + (from.getYear() % 100);
            default -> String.valueOf(from.getYear());
        };
    }

    public Map<String, Object> view() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        m.put("from", from.toString());
        m.put("to", to.toString());
        m.put("label", label);
        return m;
    }
}
