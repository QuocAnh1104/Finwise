package com.finwise.service;

import com.finwise.common.Money;
import com.finwise.common.Times;
import com.finwise.entity.Account;
import com.finwise.entity.Debt;
import com.finwise.entity.Txn;
import com.finwise.repo.AccountRepo;
import com.finwise.repo.DebtPaymentRepo;
import com.finwise.repo.TxnRepo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/**
 * Bộ đánh giá cảnh báo (M6, JOB-04 / JOB-05): BudgetAlertEvaluator, AnomalyDetector, LowBalanceEvaluator,
 * DebtReminderScheduler. Mọi thông báo đi qua {@link NotificationService#publish} có khóa chống trùng.
 */
@Slf4j
@Service
public class AlertEngine {

    private final AlertSettingsService settingsService;
    private final NotificationService notifications;
    private final SpendingQuery query;
    private final CategoryService categories;
    private final TxnRepo txns;
    private final AccountRepo accounts;
    private final DebtService debts;
    private final DebtPaymentRepo payments;
    private final TransactionTemplate tx;
    private final ExecutorService executor;
    private final Clock clock;

    public AlertEngine(AlertSettingsService settingsService, NotificationService notifications, SpendingQuery query,
                       CategoryService categories, TxnRepo txns, AccountRepo accounts, DebtService debts, DebtPaymentRepo payments,
                       TransactionTemplate tx, ExecutorService backgroundExecutor, Clock clock) {
        this.settingsService = settingsService;
        this.notifications = notifications;
        this.query = query;
        this.categories = categories;
        this.txns = txns;
        this.accounts = accounts;
        this.debts = debts;
        this.payments = payments;
        this.tx = tx;
        this.executor = backgroundExecutor;
        this.clock = clock;
    }

    /** Sau mỗi lần đồng bộ: đánh giá ngay (thông báo bất thường ≤ 2 phút sau khi giao dịch được đồng bộ). */
    @EventListener
    public void onSync(SyncCompletedEvent e) {
        executor.submit(() -> {
            try {
                evaluate(e.userId(), e.newTransactionIds(), e.initial());
            } catch (Exception ex) {
                log.warn("Đánh giá cảnh báo lỗi cho {}: {}", e.userId(), ex.getMessage());
            }
        });
    }

    public void evaluate(String userId, List<String> newTxnIds, boolean initial) {
        AlertSettingsService.Settings s = settingsService.settings(userId);
        tx.executeWithoutResult(st -> {
            budget(userId, s);
            // Lần đồng bộ đầu nhập 90+ ngày lịch sử: chỉ xét bất thường cho giao dịch 3 ngày gần nhất
            anomalies(userId, s, newTxnIds, initial ? Times.today(clock).minusDays(3) : null);
            lowBalance(userId, s);
        });
    }

    // ---------- Ngân sách ----------
    void budget(String userId, AlertSettingsService.Settings s) {
        if (!s.budgetEnabled() || s.budgets().isEmpty()) {
            return;
        }
        YearMonth month = Times.thisMonth(clock);
        SpendingQuery.Totals t = query.totals(userId, month.atDay(1), month.atEndOfMonth(), null);
        for (Map.Entry<String, Long> e : s.budgets().entrySet()) {
            long limit = e.getValue();
            if (limit <= 0) {
                continue;
            }
            long spent = t.expenseByCategory().getOrDefault(e.getKey(), 0L);
            double pct = spent * 100.0 / limit;
            String name = categories.name(e.getKey());
            String body = "Bạn đã chi " + Money.vnd(spent) + " / " + Money.vnd(limit) + " (" + Math.round(pct) + "%)";
            var target = new NotificationService.Target("category", e.getKey(), "/analytics?category=" + e.getKey());
            if (pct >= 100) {
                notifications.publish(userId, "budget:" + e.getKey() + ":" + month + ":100", "budget", "warning",
                        "Vượt ngân sách " + name, body, target);
            } else if (pct >= s.thresholdPercent()) {
                notifications.publish(userId, "budget:" + e.getKey() + ":" + month + ":" + s.thresholdPercent(), "budget", "info",
                        "Sắp chạm ngân sách " + name, body, target);
            }
        }
    }

    // ---------- Giao dịch bất thường ----------
    void anomalies(String userId, AlertSettingsService.Settings s, List<String> ids, LocalDate onlyAfter) {
        if (!s.anomalyEnabled() || ids == null || ids.isEmpty()) {
            return;
        }
        LocalDate today = Times.today(clock);
        LocalDate first = query.firstDataDate(userId);
        boolean enoughHistory = first != null && !first.isAfter(today.minusDays(30));
        Map<String, Account> accountMap = new java.util.HashMap<>();
        accounts.findByUserIdOrderByCreatedAt(userId).forEach(a -> accountMap.put(a.getId(), a));
        for (Txn t : txns.findAllById(ids)) {
            if (t.getAmount() >= 0 || t.isTransfer() || !"posted".equals(t.getStatus()) || !userId.equals(t.getUserId())) {
                continue;
            }
            Account acc = accountMap.get(t.getAccountId());
            if (acc == null || !acc.spending()) {
                continue;
            }
            if (onlyAfter != null && t.getDate().isBefore(onlyAfter)) {
                continue;
            }
            List<String> reasons = reasons(userId, t, s, enoughHistory);
            if (reasons.isEmpty()) {
                continue;
            }
            long abs = -t.getAmount();
            Account a = accountMap.get(t.getAccountId());
            String body = Money.vnd(t.getAmount()) + " tại '" + t.getMerchantName() + "'"
                    + (a == null ? "" : " · " + a.label()) + " · " + String.join(", ", reasons);
            notifications.publish(userId, "anomaly:" + t.getId(), "anomaly", abs >= s.anomalyThreshold() ? "critical" : "warning",
                    "Giao dịch bất thường", body, new NotificationService.Target("transaction", t.getId(), "/transactions/" + t.getId()));
        }
    }

    /** Luật ngưỡng + thống kê (trung vị + MAD) + merchant mới + giờ bất thường. Người dùng mới chỉ dùng luật ngưỡng. */
    List<String> reasons(String userId, Txn t, AlertSettingsService.Settings s, boolean enoughHistory) {
        long abs = -t.getAmount();
        List<String> reasons = new ArrayList<>();
        boolean statOutlier = false;
        if (enoughHistory) {
            List<Long> hist = txns.categoryHistory(userId, t.getCategoryId(), t.getDate().minusDays(180), t.getId()).stream()
                    .map(x -> -x.getAmount()).sorted().toList();
            // Thống kê chỉ xét khoản đủ lớn để tránh báo nhầm các khoản nhỏ thường ngày
            if (hist.size() >= 8 && abs >= Math.max(500_000, s.anomalyThreshold() / 10)) {
                double median = median(hist);
                List<Long> dev = hist.stream().map(v -> (long) Math.abs(v - median)).sorted().toList();
                double mad = median(dev) * 1.4826;
                statOutlier = abs > median + 3.5 * Math.max(mad, median * 0.1) && abs > 2 * median;
            }
        }
        if (statOutlier || abs >= s.anomalyThreshold()) {
            reasons.add("cao bất thường so với thói quen");
        }
        if (abs >= s.anomalyThreshold()) {
            reasons.add("vượt ngưỡng " + Money.vnd(s.anomalyThreshold()));
        }
        if (enoughHistory && s.newMerchant() && abs >= Math.max(1_000_000, s.anomalyThreshold() / 5)
                && txns.countMerchantBefore(userId, t.getMerchantKey(), t.getId(), t.getDate()) == 0) {
            reasons.add("merchant lần đầu xuất hiện");
        }
        if (s.unusualTime() && t.getDatetime() != null) {
            int hour = t.getDatetime().atZone(Times.VN).getHour();
            if (hour < 5) {
                reasons.add("thời điểm bất thường (" + hour + " giờ sáng)");
            }
        }
        return reasons;
    }

    static double median(List<Long> sorted) {
        int n = sorted.size();
        return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2.0;
    }

    // ---------- Số dư thấp ----------
    void lowBalance(String userId, AlertSettingsService.Settings s) {
        for (Account a : accounts.active(userId)) {
            if (!"depository".equals(a.getType())) {
                continue;
            }
            boolean inScope = s.lowBalanceEnabled() && (s.lowBalanceAccountIds().isEmpty() || s.lowBalanceAccountIds().contains(a.getId()));
            long balance = a.getAvailableBalance() != null ? a.getAvailableBalance() : a.getCurrentBalance();
            if (inScope && balance < s.lowBalanceThreshold()) {
                if (!a.isLowBalanceAlerted()) {
                    notifications.publish(userId, null, "low_balance", "warning", "Số dư thấp: " + a.label(),
                            "Tài khoản " + a.label() + " chỉ còn " + Money.vnd(balance) + " (dưới ngưỡng " + Money.vnd(s.lowBalanceThreshold()) + ")",
                            new NotificationService.Target("account", a.getId(), "/accounts/" + a.getId()));
                    a.setLowBalanceAlerted(true);
                    accounts.save(a);
                }
            } else if (a.isLowBalanceAlerted() && balance >= s.lowBalanceThreshold()) {
                // Đã vượt ngưỡng trở lại → lần giảm sau mới báo tiếp
                a.setLowBalanceAlerted(false);
                accounts.save(a);
            }
        }
    }

    // ---------- Nhắc thanh toán nợ ----------
    public void reminders(String userId) {
        AlertSettingsService.Settings s = settingsService.settings(userId);
        if (!s.reminderEnabled()) {
            return;
        }
        LocalDate today = Times.today(clock);
        tx.executeWithoutResult(st -> {
            for (Debt d : debts.active(userId)) {
                if (!s.reminderDebtIds().contains(d.getId())) {
                    continue;
                }
                LocalDate due = debts.nextDueDate(d);
                if (due == null || today.isBefore(due.minusDays(s.daysBefore())) || today.isAfter(due)) {
                    continue;
                }
                // Đã ghi nhận thanh toán trong kỳ này thì không nhắc
                if (payments.existsByDebtIdAndDateAfter(d.getId(), due.minusMonths(1))) {
                    continue;
                }
                long amount = d.getMonthlyPayment() == null ? d.remaining() : Math.min(d.getMonthlyPayment(), d.remaining());
                notifications.publish(userId, "reminder:" + d.getId() + ":" + due, "reminder", "info",
                        "Nhắc thanh toán: " + d.getName(), Money.vnd(amount) + " · Hạn thanh toán " + Times.vnDate(due),
                        new NotificationService.Target("debt", d.getId(), "/debts/" + d.getId()));
            }
        });
    }
}
