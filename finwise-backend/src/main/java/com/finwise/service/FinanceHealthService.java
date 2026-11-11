package com.finwise.service;

import com.finwise.common.Money;
import com.finwise.common.Times;
import com.finwise.entity.Debt;
import com.finwise.repo.UserRepo;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * FinanceHealthService (M5): Net Worth = tổng số dư tài khoản depository − tổng dư nợ còn lại (có thể âm);
 * DTI = tổng trả nợ hằng tháng ÷ thu nhập trung bình 3 tháng gần nhất × 100.
 */
@Service
public class FinanceHealthService {

    private final BankService bank;
    private final DebtService debts;
    private final SpendingQuery query;
    private final UserRepo users;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public FinanceHealthService(BankService bank, DebtService debts, SpendingQuery query, UserRepo users, JdbcTemplate jdbc, Clock clock) {
        this.bank = bank;
        this.debts = debts;
        this.query = query;
        this.users = users;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public record Snapshot(long assets, long liabilities, long monthlyDebtPayment, long monthlyIncome) {
        public long netWorth() {
            return assets - liabilities;
        }

        public Double dti() {
            return monthlyIncome <= 0 ? null : Money.round1(monthlyDebtPayment * 100.0 / monthlyIncome);
        }
    }

    public Snapshot compute(String userId) {
        long assets = bank.totalBalance(userId);
        List<Debt> active = debts.active(userId);
        long liabilities = active.stream().mapToLong(Debt::remaining).sum();
        long monthlyDebt = active.stream().mapToLong(d -> d.getMonthlyPayment() == null ? 0 : d.getMonthlyPayment()).sum();
        long income = query.averageIncome(userId, Times.thisMonth(clock), 3);
        return new Snapshot(assets, liabilities, monthlyDebt, income);
    }

    // ---------- FIN-01 ----------
    public Map<String, Object> health(String userId) {
        Snapshot s = compute(userId);
        LocalDate ref = Times.today(clock).minusDays(30);
        List<Long> old = jdbc.queryForList(
                "select net_value from net_worth_snapshots where user_id = ? and snapshot_date <= ? order by snapshot_date desc",
                Long.class, userId, ref);
        Map<String, Object> nw = new LinkedHashMap<>();
        nw.put("assets", s.assets());
        nw.put("liabilities", s.liabilities());
        nw.put("value", s.netWorth());
        if (old.isEmpty()) {
            nw.put("changeAmount", null);
            nw.put("changePercent", null);
        } else {
            long before = old.get(0);
            nw.put("changeAmount", s.netWorth() - before);
            nw.put("changePercent", Money.changePct(s.netWorth(), before));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("netWorth", nw);
        Double ratio = s.dti();
        if (ratio == null) {
            out.put("dti", null);
            out.put("dtiReason", "Chưa có dữ liệu thu nhập trong 3 tháng gần nhất để tính tỷ lệ nợ trên thu nhập.");
        } else {
            String level = ratio < 36 ? "good" : ratio <= 43 ? "fair" : "risky";
            String message = switch (level) {
                case "good" -> "Tỷ lệ nợ trên thu nhập dưới 36%, ở mức an toàn.";
                case "fair" -> "Tỷ lệ nợ trên thu nhập 36–43%, nên hạn chế vay thêm.";
                default -> "Tỷ lệ nợ trên thu nhập trên 43%, ở mức rủi ro. Hãy ưu tiên giảm nợ.";
            };
            Map<String, Object> dti = new LinkedHashMap<>();
            dti.put("monthlyDebtPayment", s.monthlyDebtPayment());
            dti.put("monthlyIncome", s.monthlyIncome());
            dti.put("ratio", ratio);
            dti.put("level", level);
            dti.put("message", message);
            out.put("dti", dti);
        }
        return out;
    }

    /** JOB-08: chụp Net Worth hằng ngày cho mọi người dùng có dữ liệu. */
    public void snapshotAll() {
        LocalDate today = Times.today(clock);
        for (var u : users.findAll()) {
            if (!"user".equals(u.getRole())) {
                continue;
            }
            Snapshot s = compute(u.getId());
            if (s.assets() == 0 && s.liabilities() == 0) {
                continue;
            }
            snapshot(u.getId(), today, s);
        }
    }

    public void snapshot(String userId, LocalDate date, Snapshot s) {
        jdbc.update("delete from net_worth_snapshots where user_id = ? and snapshot_date = ?", userId, date);
        jdbc.update("insert into net_worth_snapshots (user_id, snapshot_date, assets, liabilities, net_value) values (?, ?, ?, ?, ?)",
                userId, date, s.assets(), s.liabilities(), s.netWorth());
    }
}
