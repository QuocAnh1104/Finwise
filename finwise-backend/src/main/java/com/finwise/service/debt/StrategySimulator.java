package com.finwise.service.debt;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * StrategySimulator (M5) — mô phỏng tất định từng tháng. Mỗi tháng: cộng lãi (dư nợ × lãi suất / 12), trả tối thiểu mọi
 * khoản; phần còn lại của ngân sách (tổng tối thiểu ban đầu + trả thêm) dồn cho khoản ưu tiên. Khoản trả xong thì phần
 * tối thiểu của nó được giải phóng sang khoản kế tiếp. Snowball: dư nợ nhỏ nhất trước; Avalanche: lãi cao nhất trước.
 * "Giữ nguyên" (baseline): mỗi khoản chỉ trả mức tối thiểu của nó, không dồn.
 */
public final class StrategySimulator {

    private StrategySimulator() {
    }

    public record DebtInput(String id, String name, long balance, double rate, long minPayment) {
    }

    public record Sim(int months, long totalInterest, List<String> order, Map<String, Integer> payoffMonth,
                      Map<String, Long> firstMonthExtra) {
    }

    public enum Mode { BASELINE, SNOWBALL, AVALANCHE }

    public static Sim simulate(List<DebtInput> debts, long extra, Mode mode) {
        int n = debts.size();
        long[] bal = new long[n];
        long budget = 0;
        for (int i = 0; i < n; i++) {
            bal[i] = debts.get(i).balance();
            budget += debts.get(i).minPayment();
        }
        if (mode != Mode.BASELINE) {
            budget += extra;
        }
        long totalInterest = 0;
        Map<String, Integer> payoff = new LinkedHashMap<>();
        List<String> order = new ArrayList<>();
        Map<String, Long> firstExtra = new LinkedHashMap<>();
        int month = 0;
        while (remaining(bal) > 0) {
            month++;
            if (month > Amortization.MAX_MONTHS) {
                throw new Amortization.PaymentTooLow(debts.stream()
                        .mapToLong(d -> Amortization.minimumPayment(d.balance(), d.rate())).sum());
            }
            for (int i = 0; i < n; i++) {
                if (bal[i] > 0) {
                    long interest = Amortization.monthlyInterest(bal[i], debts.get(i).rate());
                    bal[i] += interest;
                    totalInterest += interest;
                }
            }
            long left = budget;
            for (int i = 0; i < n; i++) {
                if (bal[i] > 0) {
                    long pay = Math.min(debts.get(i).minPayment(), bal[i]);
                    if (mode == Mode.BASELINE) {
                        bal[i] -= pay;
                    } else {
                        pay = Math.min(pay, left);
                        bal[i] -= pay;
                        left -= pay;
                    }
                }
            }
            if (mode != Mode.BASELINE) {
                List<Integer> targets = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    if (bal[i] > 0) {
                        targets.add(i);
                    }
                }
                Comparator<Integer> cmp = mode == Mode.SNOWBALL
                        ? Comparator.<Integer>comparingLong(i -> bal[i]).thenComparing(i -> -debts.get(i).rate())
                        : Comparator.<Integer>comparingDouble(i -> -debts.get(i).rate()).thenComparingLong(i -> bal[i]);
                targets.sort(cmp);
                for (int i : targets) {
                    if (left <= 0) {
                        break;
                    }
                    long pay = Math.min(left, bal[i]);
                    bal[i] -= pay;
                    left -= pay;
                    if (month == 1) {
                        firstExtra.merge(debts.get(i).id(), pay, Long::sum);
                    }
                }
            }
            for (int i = 0; i < n; i++) {
                String id = debts.get(i).id();
                if (bal[i] <= 0 && !payoff.containsKey(id)) {
                    payoff.put(id, month);
                    order.add(id);
                }
            }
        }
        return new Sim(month, totalInterest, order, payoff, firstExtra);
    }

    private static long remaining(long[] bal) {
        long s = 0;
        for (long b : bal) {
            s += Math.max(0, b);
        }
        return s;
    }
}
