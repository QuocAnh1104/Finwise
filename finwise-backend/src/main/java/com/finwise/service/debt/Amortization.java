package com.finwise.service.debt;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * AmortizationCalculator (M5) — hàm thuần. Công thức (API_CONTRACT §8): lãi tháng = dư nợ đầu tháng × lãi suất / 100 / 12
 * (làm tròn đến đồng); gốc trả = tiền trả − lãi; kỳ cuối trả đúng phần còn lại. Lãi suất cố định.
 */
public final class Amortization {

    public static final int MAX_MONTHS = 600;

    private Amortization() {
    }

    public record Row(int no, LocalDate date, long payment, long principal, long interest, long balance) {
    }

    public record Result(int months, long totalInterest, long totalPayment, LocalDate payoffDate, List<Row> rows) {
    }

    /** Tiền trả không đủ trả lãi tháng đầu (không bao giờ trả hết). */
    public static final class PaymentTooLow extends RuntimeException {
        private final long minimum;

        public PaymentTooLow(long minimum) {
            super(null, null, false, false);
            this.minimum = minimum;
        }

        public long minimum() {
            return minimum;
        }
    }

    public static long monthlyInterest(long balance, double ratePercent) {
        return Math.round(balance * ratePercent / 100.0 / 12.0);
    }

    /** Mức trả tối thiểu để dư nợ giảm: lãi tháng đầu + 1 đồng. */
    public static long minimumPayment(long balance, double ratePercent) {
        return monthlyInterest(balance, ratePercent) + 1;
    }

    /**
     * @param firstDate ngày trả kỳ đầu; các kỳ sau cách nhau 1 tháng (giữ ngày trong tháng, kẹp cuối tháng)
     */
    public static Result schedule(long balance, double ratePercent, long payment, LocalDate firstDate) {
        if (balance <= 0) {
            return new Result(0, 0, 0, null, List.of());
        }
        if (payment <= monthlyInterest(balance, ratePercent)) {
            throw new PaymentTooLow(minimumPayment(balance, ratePercent));
        }
        List<Row> rows = new ArrayList<>();
        long b = balance;
        long totalInterest = 0;
        long totalPayment = 0;
        int n = 0;
        while (b > 0 && n < MAX_MONTHS) {
            n++;
            long interest = monthlyInterest(b, ratePercent);
            long principal = Math.min(payment - interest, b);
            long pay = principal + interest;
            b -= principal;
            totalInterest += interest;
            totalPayment += pay;
            rows.add(new Row(n, firstDate == null ? null : addMonths(firstDate, n - 1), pay, principal, interest, b));
        }
        if (b > 0) {
            throw new PaymentTooLow(minimumPayment(balance, ratePercent));
        }
        return new Result(n, totalInterest, totalPayment, rows.isEmpty() ? null : rows.get(rows.size() - 1).date(), rows);
    }

    /** Khoản trả đều (annuity) để trả hết {@code balance} trong {@code months} kỳ. */
    public static long annuityPayment(long balance, double ratePercent, int months) {
        if (months <= 0) {
            return balance;
        }
        double r = ratePercent / 100.0 / 12.0;
        if (r == 0) {
            return (long) Math.ceil(balance / (double) months);
        }
        return (long) Math.ceil(balance * r / (1 - Math.pow(1 + r, -months)));
    }

    public static LocalDate addMonths(LocalDate first, int months) {
        LocalDate d = first.plusMonths(months);
        int day = Math.min(first.getDayOfMonth(), d.lengthOfMonth());
        return d.withDayOfMonth(day);
    }
}
