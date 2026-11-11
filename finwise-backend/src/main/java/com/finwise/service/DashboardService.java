package com.finwise.service;

import com.finwise.common.Money;
import com.finwise.common.Times;
import com.finwise.entity.Account;
import com.finwise.entity.Category;
import com.finwise.entity.Debt;
import com.finwise.entity.Notification;
import com.finwise.entity.Txn;
import com.finwise.repo.AccountRepo;
import com.finwise.repo.NotificationRepo;
import com.finwise.repo.TxnRepo;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** DashboardService (M4, DASH-01): một lần gọi đủ cho Màn 6, cache 60 giây theo người dùng. */
@Service
public class DashboardService {

    private final BankService bank;
    private final AccountRepo accounts;
    private final SpendingQuery query;
    private final CategoryService categories;
    private final NotificationRepo notifications;
    private final DebtService debts;
    private final ForecastService forecast;
    private final InsightService insights;
    private final TxnRepo txns;
    private final DashboardCache cache;
    private final Clock clock;

    public DashboardService(BankService bank, AccountRepo accounts, SpendingQuery query, CategoryService categories,
                            NotificationRepo notifications, DebtService debts, ForecastService forecast, InsightService insights,
                            TxnRepo txns, DashboardCache cache, Clock clock) {
        this.bank = bank;
        this.accounts = accounts;
        this.query = query;
        this.categories = categories;
        this.notifications = notifications;
        this.debts = debts;
        this.forecast = forecast;
        this.insights = insights;
        this.txns = txns;
        this.cache = cache;
        this.clock = clock;
    }

    public Map<String, Object> dashboard(String userId, YearMonth month) {
        YearMonth m = month == null ? Times.thisMonth(clock) : month;
        return cache.get(userId, "dashboard:" + m, () -> build(userId, m));
    }

    Map<String, Object> build(String userId, YearMonth month) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (!bank.hasConnection(userId) && txns.firstPostedDate(userId) == null) {
            out.put("hasBankConnection", false);
            return out;
        }
        out.put("hasBankConnection", bank.hasConnection(userId));
        List<Account> active = accounts.active(userId);
        out.put("lastUpdatedAt", active.stream().map(Account::getLastSyncedAt).filter(x -> x != null).max(Comparator.naturalOrder()).orElse(null));

        // Số dư (chỉ tài khoản depository, khớp ACC-01)
        List<Account> depository = active.stream().filter(a -> "depository".equals(a.getType())).toList();
        long total = BankService.totalBalance(active);
        List<Map<String, Object>> trend = bank.balancePoints(depository.stream().map(Account::getId).toList(), 30, total);
        long first = trend.isEmpty() ? total : ((Number) trend.get(0).get("balance")).longValue();
        Map<String, Object> balance = new LinkedHashMap<>();
        balance.put("total", total);
        balance.put("changeAmount", total - first);
        Double change = Money.changePct(total, first);
        balance.put("changePercent", change == null ? 0.0 : change);
        balance.put("accounts", depository.stream().map(a -> {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("id", a.getId());
            v.put("label", a.label());
            v.put("balance", a.getCurrentBalance());
            return v;
        }).toList());
        balance.put("trend30d", trend);
        out.put("balance", balance);

        // Chi tiêu tháng: tối đa 4 danh mục lớn nhất + nhóm "Khác"
        SpendingQuery.Totals t = query.totals(userId, month.atDay(1), month.atEndOfMonth(), null);
        List<Map.Entry<String, Long>> entries = new ArrayList<>(t.expenseByCategory().entrySet());
        List<String> ids = new ArrayList<>();
        List<Long> amounts = new ArrayList<>();
        long rest = 0;
        for (int i = 0; i < entries.size(); i++) {
            var e = entries.get(i);
            if (i < 4 && !Category.OTHER.equals(e.getKey())) {
                ids.add(e.getKey());
                amounts.add(e.getValue());
            } else {
                rest += e.getValue();
            }
        }
        if (rest > 0) {
            ids.add(Category.OTHER);
            amounts.add(rest);
        }
        List<Double> shares = Money.shares(amounts);
        List<Map<String, Object>> byCat = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("categoryId", ids.get(i));
            c.put("name", categories.name(ids.get(i)));
            c.put("amount", amounts.get(i));
            c.put("percent", shares.get(i));
            byCat.add(c);
        }
        Map<String, Object> spending = new LinkedHashMap<>();
        spending.put("month", month.toString());
        spending.put("total", t.expense());
        spending.put("byCategory", byCat);
        out.put("spending", spending);

        List<Map<String, Object>> alerts = new ArrayList<>();
        for (Notification n : notifications.findByUserIdOrderByCreatedAtDesc(userId).stream().limit(3).toList()) {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("id", n.getId());
            a.put("type", n.getType());
            a.put("severity", n.getSeverity());
            a.put("title", n.getTitle());
            a.put("createdAt", n.getCreatedAt());
            a.put("read", n.getReadAt() != null);
            alerts.add(a);
        }
        out.put("recentAlerts", alerts);

        List<Map<String, Object>> six = new ArrayList<>();
        query.monthly(userId, month, 6, null).forEach((ym, tot) -> {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("month", ym.toString());
            r.put("income", tot.income());
            r.put("expense", tot.expense());
            six.add(r);
        });
        out.put("incomeExpense6m", six);

        List<Debt> all = debts.all(userId);
        if (all.isEmpty()) {
            out.put("debt", null);
        } else {
            Map<String, Object> summary = debts.summary(all);
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("remaining", summary.get("remaining"));
            d.put("paidPercent", summary.get("paidPercent"));
            List<Map<String, Object>> upcoming = debts.upcoming(all.stream().filter(Debt::active).toList(), 366);
            d.put("nextPayment", upcoming.isEmpty() ? null : upcoming.get(0));
            d.put("activeStrategy", debts.activeStrategy(userId));
            out.put("debt", d);
        }

        YearMonth next = Times.thisMonth(clock).plusMonths(1);
        out.put("forecast", forecast.tryCompute(userId, next)
                .map(f -> (Object) Map.of("month", next.toString(), "expectedSpending", f.expectedSpending()))
                .orElse(null));

        Map<String, Account> accountMap = new LinkedHashMap<>();
        accounts.findByUserIdOrderByCreatedAt(userId).forEach(a -> accountMap.put(a.getId(), a));
        List<Map<String, Object>> recent = new ArrayList<>();
        java.util.Set<String> spendingIds = query.spendingAccountIds(userId);
        List<Txn> latest = txns.findAll(org.springframework.data.jpa.domain.Specification.<Txn>where(
                        (root, q, cb) -> cb.equal(root.get("userId"), userId)),
                org.springframework.data.domain.PageRequest.of(0, 30, org.springframework.data.domain.Sort.by(
                        org.springframework.data.domain.Sort.Order.desc("date"), org.springframework.data.domain.Sort.Order.desc("createdAt"))))
                .getContent().stream().filter(tx -> spendingIds.contains(tx.getAccountId())).limit(5).toList();
        for (Txn x : latest) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", x.getId());
            r.put("merchantName", x.getMerchantName());
            r.put("amount", x.getAmount());
            r.put("date", x.getDate().toString());
            r.put("status", x.getStatus());
            r.put("accountLabel", accountMap.containsKey(x.getAccountId()) ? accountMap.get(x.getAccountId()).label() : null);
            r.put("category", categories.ref(x.getCategoryId()));
            recent.add(r);
        }
        out.put("recentTransactions", recent);
        out.put("aiInsight", insights.dashboardInsight(userId));
        out.put("generatedAt", Instant.now(clock));
        return out;
    }
}
