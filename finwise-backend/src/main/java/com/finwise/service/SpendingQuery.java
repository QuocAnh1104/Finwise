package com.finwise.service;

import com.finwise.entity.Txn;
import com.finwise.repo.TxnRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lớp truy vấn tổng hợp DUY NHẤT (M4 SpendingQuery / IncomeQuery / CashflowQuery). Tổng quan, Phân tích, báo cáo
 * xuất (M9) và công cụ chatbot (M7) đều gọi lớp này để số liệu khớp nhau.
 * Quy tắc: chỉ giao dịch đã ghi sổ (posted, API_CONTRACT §14 điểm 13), loại chuyển khoản nội bộ; chi trả về số dương.
 */
@Service
public class SpendingQuery {

    private final TxnRepo txns;
    private final com.finwise.repo.AccountRepo accounts;

    public SpendingQuery(TxnRepo txns, com.finwise.repo.AccountRepo accounts) {
        this.txns = txns;
        this.accounts = accounts;
    }

    /** Id tài khoản chi tiêu của người dùng (kể cả đã ngắt kết nối — giao dịch cũ vẫn được giữ). */
    public java.util.Set<String> spendingAccountIds(String userId) {
        return accounts.findByUserIdOrderByCreatedAt(userId).stream()
                .filter(com.finwise.entity.Account::spending)
                .map(com.finwise.entity.Account::getId)
                .collect(java.util.stream.Collectors.toSet());
    }

    public record Totals(long income, long expense, Map<String, Long> expenseByCategory, Map<String, Long> incomeByCategory,
                         Map<String, Integer> expenseCount) {
        public long net() {
            return income - expense;
        }
    }

    @Transactional(readOnly = true)
    public List<Txn> rows(String userId, LocalDate from, LocalDate to, List<String> accountIds) {
        java.util.Set<String> spending = spendingAccountIds(userId);
        return txns.posted(userId, from, to).stream()
                .filter(t -> !t.isTransfer())
                .filter(t -> spending.contains(t.getAccountId()))
                .filter(t -> accountIds == null || accountIds.isEmpty() || accountIds.contains(t.getAccountId()))
                .toList();
    }

    @Transactional(readOnly = true)
    public Totals totals(String userId, LocalDate from, LocalDate to, List<String> accountIds) {
        return totals(rows(userId, from, to, accountIds));
    }

    public static Totals totals(List<Txn> rows) {
        long income = 0;
        long expense = 0;
        Map<String, Long> byCat = new LinkedHashMap<>();
        Map<String, Long> incomeByCat = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Txn t : rows) {
            if (t.getAmount() < 0) {
                expense += -t.getAmount();
                byCat.merge(t.getCategoryId(), -t.getAmount(), Long::sum);
                counts.merge(t.getCategoryId(), 1, Integer::sum);
            } else if (t.getAmount() > 0) {
                income += t.getAmount();
                incomeByCat.merge(t.getCategoryId(), t.getAmount(), Long::sum);
            }
        }
        return new Totals(income, expense, sortDesc(byCat), sortDesc(incomeByCat), counts);
    }

    static Map<String, Long> sortDesc(Map<String, Long> m) {
        Map<String, Long> out = new LinkedHashMap<>();
        m.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue(), a.getValue())).forEach(e -> out.put(e.getKey(), e.getValue()));
        return out;
    }

    /** Thu / chi theo tháng cho {@code n} tháng kết thúc ở {@code last} (cũ → mới). */
    @Transactional(readOnly = true)
    public Map<YearMonth, Totals> monthly(String userId, YearMonth last, int n, List<String> accountIds) {
        YearMonth first = last.minusMonths(n - 1L);
        List<Txn> all = rows(userId, first.atDay(1), last.atEndOfMonth(), accountIds);
        Map<YearMonth, Totals> out = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            YearMonth ym = first.plusMonths(i);
            out.put(ym, totals(all.stream().filter(t -> YearMonth.from(t.getDate()).equals(ym)).toList()));
        }
        return out;
    }

    /** Thu nhập trung bình của 3 tháng đã trọn vẹn gần nhất (dùng cho DTI, tiết kiệm). */
    @Transactional(readOnly = true)
    public long averageIncome(String userId, YearMonth current, int months) {
        Map<YearMonth, Totals> m = monthly(userId, current.minusMonths(1), months, null);
        long withData = m.values().stream().filter(t -> t.income() > 0 || t.expense() > 0).count();
        if (withData == 0) {
            return 0;
        }
        return Math.round(m.values().stream().filter(t -> t.income() > 0 || t.expense() > 0).mapToLong(Totals::income).sum() / (double) withData);
    }

    @Transactional(readOnly = true)
    public long averageExpense(String userId, YearMonth current, int months) {
        Map<YearMonth, Totals> m = monthly(userId, current.minusMonths(1), months, null);
        long withData = m.values().stream().filter(t -> t.income() > 0 || t.expense() > 0).count();
        if (withData == 0) {
            return 0;
        }
        return Math.round(m.values().stream().filter(t -> t.income() > 0 || t.expense() > 0).mapToLong(Totals::expense).sum() / (double) withData);
    }

    public LocalDate firstDataDate(String userId) {
        return txns.firstPostedDate(userId);
    }
}
