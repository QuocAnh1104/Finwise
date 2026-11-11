package com.finwise.service;

import com.finwise.common.ApiException;
import com.finwise.common.ErrorCode;
import com.finwise.common.Lang;
import com.finwise.common.Money;
import com.finwise.common.Times;
import com.finwise.entity.RecurringStream;
import com.finwise.repo.RecurringStreamRepo;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * ForecastService (M6, F28): dự báo chi tiêu tháng tới theo danh mục = trung bình động có trọng số 3 tháng đã trọn
 * (3:2:1, gần nhất nặng nhất), không thấp hơn tổng các khoản định kỳ dự kiến rơi vào tháng đó. Cần ≥ 2 tháng dữ liệu.
 */
@Service
public class ForecastService {

    public static final String DISCLAIMER = "Dự báo là ước tính từ dữ liệu quá khứ, không phải cam kết về số tiền thực tế.";

    private final SpendingQuery query;
    private final RecurringStreamRepo streams;
    private final CategoryService categories;
    private final InsightService insights;
    private final Clock clock;

    public ForecastService(SpendingQuery query, RecurringStreamRepo streams, CategoryService categories, InsightService insights, Clock clock) {
        this.query = query;
        this.streams = streams;
        this.categories = categories;
        this.insights = insights;
        this.clock = clock;
    }

    public record Forecast(YearMonth month, long expectedSpending, long expectedIncome, Long lastCompleteSpending,
                           Map<String, Long> byCategory, Map<String, Long> average3m, Map<YearMonth, Long> actual) {
    }

    /** Ném INSUFFICIENT_DATA khi có ít hơn 2 tháng dữ liệu. */
    public Forecast compute(String userId, YearMonth target) {
        YearMonth current = Times.thisMonth(clock);
        LocalDate first = query.firstDataDate(userId);
        LocalDate today = Times.today(clock);
        if (first == null || ChronoUnit.DAYS.between(first, today) < 56) {
            throw new ApiException(ErrorCode.INSUFFICIENT_DATA, Lang.t("Cần thêm dữ liệu để dự báo (ít nhất 2 tháng giao dịch)",
                    "At least 2 months of transactions are required"));
        }
        // 3 tháng đã trọn gần nhất trước tháng mục tiêu (không vượt quá tháng hiện tại)
        YearMonth lastComplete = target.isAfter(current) ? current.minusMonths(1) : target.minusMonths(1);
        Map<YearMonth, SpendingQuery.Totals> hist = query.monthly(userId, lastComplete, 3, null);
        List<YearMonth> months = new ArrayList<>(hist.keySet());
        int[] weights = {1, 2, 3};
        Set<String> cats = new LinkedHashSet<>();
        hist.values().forEach(t -> cats.addAll(t.expenseByCategory().keySet()));
        Map<String, Long> forecast = new LinkedHashMap<>();
        Map<String, Long> avg = new LinkedHashMap<>();
        boolean fullFirst = first.isBefore(months.get(0).atDay(2));
        for (String cat : cats) {
            double wsum = 0;
            double wtot = 0;
            double sum = 0;
            int n = 0;
            for (int i = 0; i < months.size(); i++) {
                if (i == 0 && !fullFirst) {
                    continue; // tháng đầu tiên không trọn dữ liệu thì bỏ qua
                }
                long v = hist.get(months.get(i)).expenseByCategory().getOrDefault(cat, 0L);
                wsum += v * weights[i];
                wtot += weights[i];
                sum += v;
                n++;
            }
            forecast.put(cat, wtot == 0 ? 0 : Math.round(wsum / wtot / 1000.0) * 1000);
            avg.put(cat, n == 0 ? 0 : Math.round(sum / n / 1000.0) * 1000);
        }
        // Định kỳ dự kiến trong tháng mục tiêu là sàn của danh mục
        for (RecurringStream s : streams.findByUserId(userId)) {
            if ("active".equals(s.getStatus())) {
                long monthly = RecurringService.monthly(s);
                long fromRecurring = recurringOf(userId, s.getCategoryId());
                forecast.merge(s.getCategoryId(), 0L, Long::sum);
                if (forecast.get(s.getCategoryId()) < fromRecurring) {
                    forecast.put(s.getCategoryId(), fromRecurring);
                }
                avg.putIfAbsent(s.getCategoryId(), monthly);
            }
        }
        forecast.entrySet().removeIf(e -> e.getValue() == 0 && avg.getOrDefault(e.getKey(), 0L) == 0);
        Map<String, Long> sorted = SpendingQuery.sortDesc(forecast);
        long total = sorted.values().stream().mapToLong(Long::longValue).sum();
        double incW = 0;
        double incT = 0;
        for (int i = 0; i < months.size(); i++) {
            if (i == 0 && !fullFirst) {
                continue;
            }
            incW += hist.get(months.get(i)).income() * weights[i];
            incT += weights[i];
        }
        long income = incT == 0 ? 0 : Math.round(incW / incT / 1000.0) * 1000;
        Map<YearMonth, Long> actual = new LinkedHashMap<>();
        Map<YearMonth, SpendingQuery.Totals> chart = query.monthly(userId, target.isAfter(current) ? current : target.minusMonths(1), 3, null);
        chart.forEach((ym, t) -> actual.put(ym, t.expense()));
        Long lastSpend = hist.get(lastComplete) == null ? null : hist.get(lastComplete).expense();
        return new Forecast(target, total, income, lastSpend, sorted, avg, actual);
    }

    private long recurringOf(String userId, String categoryId) {
        return streams.findByUserId(userId).stream()
                .filter(s -> "active".equals(s.getStatus()) && categoryId.equals(s.getCategoryId()))
                .mapToLong(RecurringService::monthly).sum();
    }

    public Optional<Forecast> tryCompute(String userId, YearMonth target) {
        try {
            return Optional.of(compute(userId, target));
        } catch (ApiException e) {
            return Optional.empty();
        }
    }

    // ---------- FC-01 ----------
    public Map<String, Object> spending(String userId, String monthParam) {
        YearMonth target = Times.parseMonth("month", monthParam);
        if (target == null) {
            target = Times.thisMonth(clock).plusMonths(1);
        }
        Forecast f = compute(userId, target);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("expectedSpending", f.expectedSpending());
        summary.put("changePercentVsCurrent", f.lastCompleteSpending() == null ? null : Money.changePct(f.expectedSpending(), f.lastCompleteSpending()));
        summary.put("comparedMonth", target.isAfter(Times.thisMonth(clock)) ? Times.thisMonth(clock).minusMonths(1).toString() : target.minusMonths(1).toString());
        summary.put("expectedIncome", f.expectedIncome());
        summary.put("potentialSavings", f.expectedIncome() - f.expectedSpending());
        List<Map<String, Object>> actual = new ArrayList<>();
        f.actual().forEach((ym, v) -> actual.add(Map.of("month", ym.toString(), "amount", v)));
        List<Map<String, Object>> fc = new ArrayList<>();
        if (!actual.isEmpty()) {
            fc.add(actual.get(actual.size() - 1));
        }
        fc.add(Map.of("month", target.toString(), "amount", f.expectedSpending()));
        List<Map<String, Object>> byCat = new ArrayList<>();
        String topUp = null;
        double topUpPct = 0;
        for (var e : f.byCategory().entrySet()) {
            long avg = f.average3m().getOrDefault(e.getKey(), 0L);
            Double change = Money.changePct(e.getValue(), avg);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("category", categories.ref(e.getKey()));
            m.put("average3m", avg);
            m.put("forecast", e.getValue());
            m.put("changePercent", change);
            m.put("trend", change == null ? "flat" : change > 2 ? "up" : change < -2 ? "down" : "flat");
            m.put("flag", change != null && change >= 10 ? "high" : null);
            byCat.add(m);
            if (change != null && change >= 10 && change > topUpPct) {
                topUp = e.getKey();
                topUpPct = change;
            }
        }
        Map<String, Object> chart = new LinkedHashMap<>();
        chart.put("actual", actual);
        chart.put("forecast", fc);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("month", target.toString());
        out.put("summary", summary);
        out.put("chart", chart);
        out.put("byCategory", byCat);
        out.put("aiInsight", insights.forecastInsight(userId, target, summary, byCat, topUp));
        out.put("disclaimer", DISCLAIMER);
        return out;
    }
}
