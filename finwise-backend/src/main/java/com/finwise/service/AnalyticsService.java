package com.finwise.service;

import com.finwise.common.Money;
import com.finwise.common.Times;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** M4 — AN-01 chi tiêu, AN-02 thu nhập, AN-03 dòng tiền. Mọi số tiền trong AN-01 là số dương. */
@Service
public class AnalyticsService {

    private final SpendingQuery query;
    private final CategoryService categories;
    private final Clock clock;

    public AnalyticsService(SpendingQuery query, CategoryService categories, Clock clock) {
        this.query = query;
        this.categories = categories;
        this.clock = clock;
    }

    public Period period(String type, String month, String dateFrom, String dateTo) {
        return Period.resolve(type, Times.parseMonth("month", month), Times.parseDate("dateFrom", dateFrom),
                Times.parseDate("dateTo", dateTo), Times.today(clock));
    }

    // ---------- AN-01 ----------
    public Map<String, Object> spending(String userId, Period p, List<String> accountIds) {
        SpendingQuery.Totals cur = query.totals(userId, p.from(), p.to(), accountIds);
        SpendingQuery.Totals prev = query.totals(userId, p.previous().from(), p.previous().to(), accountIds);
        List<String> catIds = new ArrayList<>(cur.expenseByCategory().keySet());
        List<Double> shares = Money.shares(catIds.stream().map(id -> cur.expenseByCategory().get(id)).toList());
        List<Map<String, Object>> byCat = new ArrayList<>();
        for (int i = 0; i < catIds.size(); i++) {
            String id = catIds.get(i);
            long amount = cur.expenseByCategory().get(id);
            long before = prev.expenseByCategory().getOrDefault(id, 0L);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("category", categories.ref(id));
            m.put("amount", amount);
            m.put("percent", shares.get(i));
            m.put("transactionCount", cur.expenseCount().getOrDefault(id, 0));
            m.put("previousAmount", before);
            m.put("changePercent", Money.changePct(amount, before));
            byCat.add(m);
        }
        // Danh mục chỉ có ở kỳ trước (kỳ này = 0)
        for (var e : prev.expenseByCategory().entrySet()) {
            if (!cur.expenseByCategory().containsKey(e.getKey())) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("category", categories.ref(e.getKey()));
                m.put("amount", 0L);
                m.put("percent", 0.0);
                m.put("transactionCount", 0);
                m.put("previousAmount", e.getValue());
                m.put("changePercent", -100.0);
                byCat.add(m);
            }
        }
        List<Map<String, Object>> trend = new ArrayList<>();
        for (Period t : p.trend(6)) {
            trend.add(point(t, query.totals(userId, t.from(), t.to(), accountIds).expense()));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("period", p.view());
        out.put("total", cur.expense());
        out.put("previousTotal", prev.expense());
        out.put("changePercent", Money.changePct(cur.expense(), prev.expense()));
        out.put("byCategory", byCat);
        out.put("trend", trend);
        return out;
    }

    private static Map<String, Object> point(Period t, long amount) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("label", t.shortLabel());
        m.put("from", t.from().toString());
        m.put("amount", amount);
        return m;
    }

    // ---------- AN-02 ----------
    public Map<String, Object> income(String userId, Period p, List<String> accountIds) {
        SpendingQuery.Totals cur = query.totals(userId, p.from(), p.to(), accountIds);
        SpendingQuery.Totals prev = query.totals(userId, p.previous().from(), p.previous().to(), accountIds);
        List<String> ids = new ArrayList<>(cur.incomeByCategory().keySet());
        List<Double> shares = Money.shares(ids.stream().map(id -> cur.incomeByCategory().get(id)).toList());
        List<Map<String, Object>> bySource = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("source", categories.name(ids.get(i)));
            m.put("categoryId", ids.get(i));
            m.put("amount", cur.incomeByCategory().get(ids.get(i)));
            m.put("percent", shares.get(i));
            bySource.add(m);
        }
        List<Map<String, Object>> trend = new ArrayList<>();
        for (Period t : p.trend(6)) {
            trend.add(point(t, query.totals(userId, t.from(), t.to(), accountIds).income()));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("period", p.view());
        out.put("total", cur.income());
        out.put("previousTotal", prev.income());
        out.put("changePercent", Money.changePct(cur.income(), prev.income()));
        out.put("bySource", bySource);
        out.put("trend", trend);
        return out;
    }

    // ---------- AN-03 ----------
    public Map<String, Object> cashflow(String userId, Period p, List<String> accountIds) {
        YearMonth last = YearMonth.from(p.to());
        YearMonth first = YearMonth.from(p.from());
        long span = ChronoUnit.MONTHS.between(first, last) + 1;
        int n = span < 3 ? 6 : (int) Math.min(span, 24);
        Map<YearMonth, SpendingQuery.Totals> months = query.monthly(userId, last, n, accountIds);
        List<Map<String, Object>> rows = new ArrayList<>();
        long totalNet = 0;
        for (var e : months.entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("month", e.getKey().toString());
            m.put("income", e.getValue().income());
            m.put("expense", e.getValue().expense());
            m.put("net", e.getValue().net());
            totalNet += e.getValue().net();
            rows.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("period", p.view());
        out.put("months", rows);
        out.put("totalNet", totalNet);
        return out;
    }

    public LocalDate today() {
        return Times.today(clock);
    }
}
