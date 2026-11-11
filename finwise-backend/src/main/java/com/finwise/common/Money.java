package com.finwise.common;

import java.util.ArrayList;
import java.util.List;

/** Định dạng tiền VND kiểu Việt Nam (25.000.000 đ) và tính phần trăm. */
public final class Money {

    private Money() {
    }

    public static String vnd(long amount) {
        String digits = String.valueOf(Math.abs(amount));
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (int i = digits.length() - 1; i >= 0; i--) {
            sb.append(digits.charAt(i));
            if (++count % 3 == 0 && i > 0) {
                sb.append('.');
            }
        }
        return (amount < 0 ? "-" : "") + sb.reverse() + " đ";
    }

    /** Phần trăm làm tròn 1 chữ số. */
    public static double pct(double part, double whole) {
        if (whole == 0) {
            return 0;
        }
        return Math.round(part / whole * 1000.0) / 10.0;
    }

    public static Double pctOrNull(double part, double whole) {
        return whole == 0 ? null : pct(part, whole);
    }

    public static Double changePct(double current, double previous) {
        return previous == 0 ? null : Math.round((current - previous) / Math.abs(previous) * 1000.0) / 10.0;
    }

    public static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    /**
     * Tỷ lệ phần trăm (1 chữ số) có tổng đúng 100,0 bằng phương pháp phần dư lớn nhất.
     */
    public static List<Double> shares(List<Long> parts) {
        long total = parts.stream().mapToLong(Long::longValue).sum();
        List<Double> out = new ArrayList<>();
        if (total <= 0) {
            parts.forEach(p -> out.add(0.0));
            return out;
        }
        long[] tenths = new long[parts.size()];
        double[] remainders = new double[parts.size()];
        long sum = 0;
        for (int i = 0; i < parts.size(); i++) {
            double exact = parts.get(i) * 1000.0 / total;
            tenths[i] = (long) Math.floor(exact);
            remainders[i] = exact - tenths[i];
            sum += tenths[i];
        }
        while (sum < 1000) {
            int best = 0;
            for (int i = 1; i < remainders.length; i++) {
                if (remainders[i] > remainders[best]) {
                    best = i;
                }
            }
            tenths[best]++;
            remainders[best] = -1;
            sum++;
        }
        for (long t : tenths) {
            out.add(t / 10.0);
        }
        return out;
    }
}
