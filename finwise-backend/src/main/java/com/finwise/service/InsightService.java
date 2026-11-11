package com.finwise.service;

import com.finwise.common.Money;
import com.finwise.common.Times;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

/**
 * InsightService (M4): "gợi ý của trợ lý AI" cho Tổng quan và Dự báo. Lưu theo ngày (bảng ai_insights) để không gọi
 * LLM mỗi lần mở trang. Lần đầu trong ngày trả nhận định do code soạn từ số liệu, đồng thời nhờ LLM diễn đạt lại ở nền
 * (JOB-07 lúc 06:00 làm sẵn cho mọi người dùng).
 */
@Slf4j
@Service
public class InsightService {

    private final SpendingQuery query;
    private final AlertSettingsService alertSettings;
    private final CategoryService categories;
    private final AiNarration narration;
    private final JdbcTemplate jdbc;
    private final ExecutorService executor;
    private final Clock clock;
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();

    public InsightService(SpendingQuery query, AlertSettingsService alertSettings, CategoryService categories, AiNarration narration,
                          JdbcTemplate jdbc, ExecutorService backgroundExecutor, Clock clock) {
        this.query = query;
        this.alertSettings = alertSettings;
        this.categories = categories;
        this.narration = narration;
        this.jdbc = jdbc;
        this.executor = backgroundExecutor;
        this.clock = clock;
    }

    record Stored(String text, String chatPrompt, Instant generatedAt, String by) {
    }

    private Stored load(String userId, String type, LocalDate date) {
        List<Stored> rows = jdbc.query("select content, chat_prompt, generated_at, generated_by from ai_insights where user_id = ? and insight_type = ? and insight_date = ?",
                (rs, i) -> new Stored(rs.getString(1), rs.getString(2), rs.getTimestamp(3).toInstant(), rs.getString(4)), userId, type, date);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void save(String userId, String type, LocalDate date, String text, String prompt, String by) {
        jdbc.update("delete from ai_insights where user_id = ? and insight_type = ? and insight_date = ?", userId, type, date);
        jdbc.update("insert into ai_insights (user_id, insight_type, insight_date, content, chat_prompt, generated_by, generated_at) values (?, ?, ?, ?, ?, ?, ?)",
                userId, type, date, text, prompt, by, Timestamp.from(clock.instant()));
    }

    /** Dữ liệu cho nhận định Tổng quan: chi tiêu tháng này theo danh mục so với ngân sách và tháng trước. */
    Map<String, Object> dashboardData(String userId) {
        YearMonth month = Times.thisMonth(clock);
        SpendingQuery.Totals cur = query.totals(userId, month.atDay(1), Times.today(clock), null);
        LocalDate prevSameDay = Times.today(clock).minusMonths(1);
        SpendingQuery.Totals prev = query.totals(userId, month.minusMonths(1).atDay(1), prevSameDay, null);
        Map<String, Long> budgets = alertSettings.settings(userId).budgets();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("month", month.toString());
        data.put("dayOfMonth", Times.today(clock).getDayOfMonth());
        data.put("spentThisMonth", Money.vnd(cur.expense()));
        data.put("spentSamePeriodLastMonth", Money.vnd(prev.expense()));
        data.put("incomeThisMonth", Money.vnd(cur.income()));
        Map<String, Object> cats = new LinkedHashMap<>();
        cur.expenseByCategory().forEach((id, v) -> {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("spent", Money.vnd(v));
            c.put("budget", budgets.get(id) == null ? null : Money.vnd(budgets.get(id)));
            c.put("percentOfBudget", budgets.get(id) == null || budgets.get(id) == 0 ? null : Math.round(v * 100.0 / budgets.get(id)));
            cats.put(categories.name(id), c);
        });
        data.put("byCategory", cats);
        return data;
    }

    String ruleDashboardText(String userId) {
        YearMonth month = Times.thisMonth(clock);
        SpendingQuery.Totals cur = query.totals(userId, month.atDay(1), Times.today(clock), null);
        if (cur.expense() == 0 && cur.income() == 0) {
            return null;
        }
        Map<String, Long> budgets = alertSettings.settings(userId).budgets();
        String worst = null;
        double worstPct = 0;
        for (var e : budgets.entrySet()) {
            long spent = cur.expenseByCategory().getOrDefault(e.getKey(), 0L);
            if (e.getValue() > 0) {
                double pct = spent * 100.0 / e.getValue();
                if (pct > worstPct) {
                    worstPct = pct;
                    worst = e.getKey();
                }
            }
        }
        if (worst != null && worstPct >= 100) {
            return "Chi tiêu " + categories.name(worst) + " tháng này đã vượt ngân sách " + Math.round(worstPct - 100)
                    + "%. Bạn có thể cắt giảm vài khoản " + categories.name(worst).toLowerCase() + " mỗi tuần để về mức kế hoạch.";
        }
        if (worst != null && worstPct >= 80) {
            return "Bạn đã dùng " + Math.round(worstPct) + "% ngân sách " + categories.name(worst)
                    + " của tháng này. Hãy chi tiêu chậm lại ở danh mục này trong những ngày còn lại.";
        }
        if (!cur.expenseByCategory().isEmpty()) {
            var top = cur.expenseByCategory().entrySet().iterator().next();
            return categories.name(top.getKey()) + " đang là khoản chi lớn nhất tháng này (" + Money.vnd(top.getValue()) + ", "
                    + Math.round(Money.pct(top.getValue(), cur.expense())) + "% tổng chi). Đặt ngân sách cho danh mục này để dễ kiểm soát hơn.";
        }
        return "Tháng này bạn đã nhận " + Money.vnd(cur.income()) + ". Hãy đặt mục tiêu tiết kiệm ngay từ đầu tháng.";
    }

    /** aiInsight của DASH-01 (null khi chưa có dữ liệu). */
    public Map<String, Object> dashboardInsight(String userId) {
        LocalDate today = Times.today(clock);
        Stored s = load(userId, "dashboard", today);
        if (s == null) {
            String text = ruleDashboardText(userId);
            if (text == null) {
                return null;
            }
            String prompt = "Phân tích chi tiêu tháng " + Times.thisMonth(clock).getMonthValue() + " của tôi";
            save(userId, "dashboard", today, text, prompt, "rule");
            s = new Stored(text, prompt, clock.instant(), "rule");
            refineAsync(userId, "dashboard", today, prompt);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("text", s.text());
        m.put("generatedAt", s.generatedAt());
        m.put("chatPrompt", s.chatPrompt());
        return m;
    }

    private void refineAsync(String userId, String type, LocalDate date, String prompt) {
        String key = userId + type + date;
        if (!inFlight.add(key)) {
            return;
        }
        executor.submit(() -> {
            try {
                Map<String, Object> data = dashboardData(userId);
                narration.insight("Viết 1–2 câu nhận định ngắn, thân thiện về chi tiêu tháng này kèm 1 gợi ý hành động cụ thể. "
                        + "Ưu tiên danh mục vượt hoặc sắp chạm ngân sách.", data).ifPresent(text -> save(userId, type, date, text, prompt, "llm"));
            } catch (Exception e) {
                log.debug("Không tạo được nhận định AI: {}", e.getMessage());
            } finally {
                inFlight.remove(key);
            }
        });
    }

    /** JOB-07: tạo sẵn nhận định cho người dùng (gọi tuần tự, mỗi người một lượt LLM). */
    public void generateDaily(String userId) {
        LocalDate today = Times.today(clock);
        Stored s = load(userId, "dashboard", today);
        if (s != null && "llm".equals(s.by())) {
            return;
        }
        String rule = ruleDashboardText(userId);
        if (rule == null) {
            return;
        }
        String prompt = "Phân tích chi tiêu tháng " + Times.thisMonth(clock).getMonthValue() + " của tôi";
        String text = narration.insight("Viết 1–2 câu nhận định ngắn, thân thiện về chi tiêu tháng này kèm 1 gợi ý hành động cụ thể. "
                + "Ưu tiên danh mục vượt hoặc sắp chạm ngân sách.", dashboardData(userId)).orElse(rule);
        save(userId, "dashboard", today, text, prompt, text.equals(rule) ? "rule" : "llm");
    }

    /** aiInsight của FC-01: nhận định + hành động gợi ý (đặt ngân sách cho danh mục tăng mạnh nhất). */
    public Map<String, Object> forecastInsight(String userId, YearMonth target, Map<String, Object> summary,
                                               List<Map<String, Object>> byCat, String topUpCategory) {
        LocalDate today = Times.today(clock);
        String type = "forecast:" + target;
        Stored s = load(userId, type, today);
        String text;
        if (s != null) {
            text = s.text();
        } else {
            if (topUpCategory != null) {
                Map<String, Object> row = byCat.stream().filter(r -> topUpCategory.equals(((Map<?, ?>) r.get("category")).get("id"))).findFirst().orElse(Map.of());
                text = "Chi tiêu " + categories.name(topUpCategory) + " có xu hướng tăng " + Math.round(((Number) row.getOrDefault("changePercent", 0)).doubleValue())
                        + "% vào tháng " + target.getMonthValue() + ". Hãy đặt ngân sách cho danh mục này để không vượt kế hoạch.";
            } else {
                text = "Chi tiêu dự kiến tháng " + target.getMonthValue() + " khoảng " + Money.vnd(((Number) summary.get("expectedSpending")).longValue())
                        + ", ổn định so với các tháng trước. Bạn có thể để dành khoảng " + Money.vnd(((Number) summary.get("potentialSavings")).longValue()) + ".";
            }
            save(userId, type, today, text, null, "rule");
            String ruleText = text;
            String key = userId + type + today;
            if (inFlight.add(key)) {
                executor.submit(() -> {
                    try {
                        narration.insight("Viết 1–2 câu nhận định về dự báo chi tiêu tháng tới và 1 gợi ý hành động. Nhắc rằng đây là ước tính.",
                                Map.of("month", target.toString(), "summary", summary, "byCategory", byCat))
                                .ifPresent(t -> save(userId, type, today, t, null, "llm"));
                    } catch (Exception e) {
                        log.debug("Không tạo được nhận định dự báo: {} ({})", e.getMessage(), ruleText.length());
                    } finally {
                        inFlight.remove(key);
                    }
                });
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("text", text);
        if (topUpCategory != null) {
            m.put("suggestedAction", Map.of("label", "Đặt ngân sách " + categories.name(topUpCategory),
                    "route", "/alert-settings?focus=budget&category=" + topUpCategory));
        } else {
            m.put("suggestedAction", null);
        }
        m.put("sources", List.of());
        return m;
    }
}
