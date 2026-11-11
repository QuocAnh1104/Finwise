package com.finwise.ai;

import com.finwise.common.ApiException;
import com.finwise.common.Ids;
import com.finwise.common.Money;
import com.finwise.common.Times;
import com.finwise.entity.Account;
import com.finwise.entity.Category;
import com.finwise.entity.RecurringStream;
import com.finwise.entity.Txn;
import com.finwise.repo.AccountRepo;
import com.finwise.repo.RecurringStreamRepo;
import com.finwise.repo.TxnRepo;
import com.finwise.service.AlertSettingsService;
import com.finwise.service.BankService;
import com.finwise.service.CategoryService;
import com.finwise.service.DebtService;
import com.finwise.service.FinanceHealthService;
import com.finwise.service.ForecastService;
import com.finwise.service.Period;
import com.finwise.service.RecurringService;
import com.finwise.service.SpendingQuery;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Công cụ dữ liệu của chatbot (BACKEND_MODULES_AND_APIS §4). Mỗi công cụ chỉ nhận {@code userId} từ phiên đăng nhập
 * (không bao giờ từ nội dung chat), gọi CÙNG lớp truy vấn với các màn hình (M2–M6) để số trong chat khớp màn hình.
 * Số tiền trả về đã định dạng ("8.500.000 đ") để LLM chỉ việc diễn đạt.
 */
@Component
public class ChatTools {

    /** Kết quả một công cụ: dữ liệu cho prompt + nguồn trích dẫn loại "data". */
    public record ToolResult(String tool, Map<String, Object> data, Map<String, Object> source) {
    }

    private static final Set<String> ESSENTIAL = Set.of("cat_debt", "cat_bills", "cat_health", "cat_edu");
    private static final Set<String> DISCRETIONARY = Set.of("cat_food", "cat_shop", "cat_ent");

    private final BankService bank;
    private final AccountRepo accounts;
    private final TxnRepo txns;
    private final SpendingQuery query;
    private final CategoryService categories;
    private final RecurringStreamRepo streams;
    private final AlertSettingsService alertSettings;
    private final DebtService debts;
    private final ForecastService forecast;
    private final FinanceHealthService health;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public ChatTools(BankService bank, AccountRepo accounts, TxnRepo txns, SpendingQuery query, CategoryService categories,
                     RecurringStreamRepo streams, AlertSettingsService alertSettings, DebtService debts, ForecastService forecast,
                     FinanceHealthService health, JdbcTemplate jdbc, Clock clock) {
        this.bank = bank;
        this.accounts = accounts;
        this.txns = txns;
        this.query = query;
        this.categories = categories;
        this.streams = streams;
        this.alertSettings = alertSettings;
        this.debts = debts;
        this.forecast = forecast;
        this.health = health;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    static String vnd(long v) {
        return Money.vnd(v);
    }

    private static Map<String, Object> source(String title, String label) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("id", "src_" + Ids.token(4));
        s.put("type", "data");
        s.put("title", title);
        s.put("label", label);
        return s;
    }

    /** Chạy công cụ, ghi tool_call_logs (tên, thời gian, lỗi — không lưu dữ liệu tài chính). */
    public ToolResult run(String userId, String tool, Supplier<ToolResult> body) {
        long started = System.nanoTime();
        String error = null;
        try {
            return body.get();
        } catch (ApiException e) {
            error = e.code().name();
            return new ToolResult(tool, Map.of("error", e.getMessage()), null);
        } catch (RuntimeException e) {
            error = e.getClass().getSimpleName();
            throw e;
        } finally {
            try {
                jdbc.update("insert into tool_call_logs (id, user_id, message_id, tool, duration_ms, error, created_at) values (?, ?, null, ?, ?, ?, ?)",
                        Ids.uuid(), userId, tool, (int) ((System.nanoTime() - started) / 1_000_000), error, Timestamp.from(clock.instant()));
            } catch (Exception ignored) {
                // không chặn câu trả lời
            }
        }
    }

    // ---------- get_balances (F11) ----------
    @Transactional(readOnly = true)
    public ToolResult balances(String userId) {
        List<Account> list = accounts.active(userId);
        List<Map<String, Object>> items = new ArrayList<>();
        for (Account a : list) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("account", a.label());
            m.put("type", "depository".equals(a.getType()) ? "tài khoản thanh toán / tiết kiệm" : "credit".equals(a.getType()) ? "thẻ tín dụng (dư nợ)" : a.getType());
            m.put("currentBalance", vnd(a.getCurrentBalance()));
            if (a.getAvailableBalance() != null) {
                m.put("availableBalance", vnd(a.getAvailableBalance()));
            }
            if (a.getCreditLimit() != null) {
                m.put("creditLimit", vnd(a.getCreditLimit()));
            }
            m.put("lastSyncedAt", a.getLastSyncedAt() == null ? null : Times.vn(a.getLastSyncedAt()).toString());
            items.add(m);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("accounts", items);
        data.put("totalBalance", vnd(BankService.totalBalance(list)));
        data.put("note", "Tổng số dư chỉ cộng tài khoản thanh toán / tiết kiệm, không trừ dư nợ thẻ tín dụng.");
        if (list.isEmpty()) {
            data.put("empty", "Người dùng chưa kết nối tài khoản ngân hàng nào.");
        }
        return new ToolResult("get_balances", data, source("Số dư tài khoản", list.size() + " tài khoản"));
    }

    // ---------- get_transactions (F13) ----------
    @Transactional(readOnly = true)
    public ToolResult transactions(String userId, IntentRouter.Params p) {
        LocalDate today = Times.today(clock);
        LocalDate from = p.dateFrom() != null ? p.dateFrom() : p.month() != null ? p.month().atDay(1) : today.minusDays(29);
        LocalDate to = p.dateTo() != null ? p.dateTo() : p.month() != null ? p.month().atEndOfMonth() : today;
        String merchant = p.merchant() == null ? null : com.finwise.common.Text.fold(p.merchant());
        Map<String, Account> accMap = new LinkedHashMap<>();
        accounts.findByUserIdOrderByCreatedAt(userId).forEach(a -> accMap.put(a.getId(), a));
        List<Txn> rows = txns.posted(userId, from, to).stream()
                .filter(t -> p.categoryId() == null || p.categoryId().equals(t.getCategoryId()))
                .filter(t -> merchant == null || t.getSearchText().contains(merchant))
                .sorted((a, b) -> b.getDate().compareTo(a.getDate()))
                .toList();
        List<Map<String, Object>> items = new ArrayList<>();
        for (Txn t : rows.stream().limit(50).toList()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("date", Times.vnDate(t.getDate()));
            m.put("merchant", t.getMerchantName());
            m.put("amount", vnd(t.getAmount()));
            m.put("category", categories.name(t.getCategoryId()));
            Account a = accMap.get(t.getAccountId());
            m.put("account", a == null ? null : a.label());
            if (t.isRecurring()) {
                m.put("recurring", true);
            }
            items.add(m);
        }
        long spent = rows.stream().filter(t -> t.getAmount() < 0 && !t.isTransfer()).mapToLong(t -> -t.getAmount()).sum();
        long received = rows.stream().filter(t -> t.getAmount() > 0 && !t.isTransfer()).mapToLong(Txn::getAmount).sum();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("range", Times.vnDate(from) + " – " + Times.vnDate(to));
        data.put("filter", p.categoryId() == null ? null : categories.name(p.categoryId()));
        data.put("count", rows.size());
        data.put("totalSpent", vnd(spent));
        data.put("totalReceived", vnd(received));
        data.put("transactions", items);
        if (rows.size() > 50) {
            data.put("truncated", "Chỉ liệt kê 50 giao dịch gần nhất trên tổng số " + rows.size());
        }
        String label = rows.size() + " giao dịch" + (p.categoryId() == null ? "" : " " + categories.name(p.categoryId()));
        return new ToolResult("get_transactions", data, source("Giao dịch " + Times.vnDate(from) + " – " + Times.vnDate(to), label));
    }

    // ---------- spending_summary (F16) ----------
    @Transactional(readOnly = true)
    public ToolResult spending(String userId, IntentRouter.Params p) {
        LocalDate today = Times.today(clock);
        Period period = p.dateFrom() != null && p.dateTo() != null
                ? Period.resolve("custom", null, p.dateFrom(), p.dateTo(), today)
                : Period.month(p.month() != null ? p.month() : YearMonth.from(today));
        Period prev = period.previous();
        boolean currentMonth = "month".equals(period.type()) && YearMonth.from(period.from()).equals(YearMonth.from(today));
        // Tháng hiện tại so với cùng kỳ tháng trước (đến cùng ngày) để công bằng
        LocalDate prevTo = currentMonth ? today.minusMonths(1) : prev.to();
        SpendingQuery.Totals cur = query.totals(userId, period.from(), currentMonth ? today : period.to(), null);
        SpendingQuery.Totals before = query.totals(userId, prev.from(), prevTo, null);
        SpendingQuery.Totals prevFull = query.totals(userId, prev.from(), prev.to(), null);
        List<Map<String, Object>> byCat = new ArrayList<>();
        int i = 0;
        for (var e : cur.expenseByCategory().entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("category", categories.name(e.getKey()));
            m.put("amount", vnd(e.getValue()));
            m.put("percentOfTotal", Money.pct(e.getValue(), cur.expense()));
            m.put("transactionCount", cur.expenseCount().getOrDefault(e.getKey(), 0));
            long b = before.expenseByCategory().getOrDefault(e.getKey(), 0L);
            m.put("samePeriodPrevious", vnd(b));
            m.put("changePercent", Money.changePct(e.getValue(), b));
            m.put("rank", ++i);
            byCat.add(m);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("period", period.label() + (currentMonth ? " (đến " + Times.vnDate(today) + ")" : ""));
        data.put("totalSpent", vnd(cur.expense()));
        data.put("totalIncome", vnd(cur.income()));
        data.put("net", vnd(cur.net()));
        data.put("previousPeriod", prev.label() + (currentMonth ? " (cùng kỳ đến " + Times.vnDate(prevTo) + ")" : ""));
        data.put("previousSpent", vnd(before.expense()));
        data.put("changePercentVsPrevious", Money.changePct(cur.expense(), before.expense()));
        if (currentMonth) {
            data.put("previousMonthFullSpent", vnd(prevFull.expense()));
        }
        data.put("byCategory", byCat);
        if (p.categoryId() != null) {
            long v = cur.expenseByCategory().getOrDefault(p.categoryId(), 0L);
            Map<String, Object> focus = new LinkedHashMap<>();
            focus.put("category", categories.name(p.categoryId()));
            focus.put("spent", vnd(v));
            focus.put("transactionCount", cur.expenseCount().getOrDefault(p.categoryId(), 0));
            focus.put("samePeriodPrevious", vnd(before.expenseByCategory().getOrDefault(p.categoryId(), 0L)));
            Long budget = alertSettings.settings(userId).budgets().get(p.categoryId());
            if (budget != null && budget > 0) {
                focus.put("monthlyBudget", vnd(budget));
                focus.put("percentOfBudget", Math.round(v * 100.0 / budget));
            }
            data.put("focus", focus);
        }
        int count = cur.expenseCount().values().stream().mapToInt(Integer::intValue).sum();
        String label = p.categoryId() != null ? cur.expenseCount().getOrDefault(p.categoryId(), 0) + " giao dịch " + categories.name(p.categoryId())
                : count + " giao dịch chi";
        String title = "month".equals(period.type()) ? "Giao dịch " + String.format("%02d/%d", period.from().getMonthValue(), period.from().getYear())
                : "Giao dịch " + period.label();
        return new ToolResult("spending_summary", data, source(title, label));
    }

    // ---------- recurring_list (F15) ----------
    @Transactional(readOnly = true)
    public ToolResult recurring(String userId) {
        List<RecurringStream> list = streams.findByUserIdOrderByNextExpectedDate(userId).stream()
                .filter(s -> "active".equals(s.getStatus())).toList();
        List<Map<String, Object>> items = new ArrayList<>();
        long monthly = 0;
        for (RecurringStream s : list) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("merchant", s.getMerchantName());
            m.put("category", categories.name(s.getCategoryId()));
            m.put("frequency", switch (s.getFrequency()) {
                case "weekly" -> "hằng tuần";
                case "biweekly" -> "2 tuần một lần";
                case "yearly" -> "hằng năm";
                default -> "hằng tháng";
            });
            m.put("averageAmount", vnd(s.getAverageAmount()));
            m.put("nextExpected", Times.vnDate(s.getNextExpectedDate()));
            items.add(m);
            monthly += RecurringService.monthly(s);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("activeStreams", items);
        data.put("monthlyTotal", vnd(monthly));
        return new ToolResult("recurring_list", data, source("Giao dịch định kỳ", list.size() + " khoản định kỳ"));
    }

    // ---------- budget_suggestion (F17) ----------
    @Transactional(readOnly = true)
    public ToolResult budgetSuggestion(String userId, IntentRouter.Params p) {
        YearMonth current = Times.thisMonth(clock);
        Map<YearMonth, SpendingQuery.Totals> hist = query.monthly(userId, current.minusMonths(1), 3, null);
        long monthsWithData = hist.values().stream().filter(t -> t.expense() > 0).count();
        Map<String, Object> data = new LinkedHashMap<>();
        if (monthsWithData < 2) {
            data.put("insufficient", "Chưa đủ dữ liệu: cần ít nhất 2 tháng giao dịch để đề xuất ngân sách.");
            return new ToolResult("budget_suggestion", data, source("Lịch sử chi tiêu 3 tháng", monthsWithData + " tháng có dữ liệu"));
        }
        Map<String, Long> fixed = new LinkedHashMap<>();
        for (RecurringStream s : streams.findByUserId(userId)) {
            if ("active".equals(s.getStatus())) {
                fixed.merge(s.getCategoryId(), RecurringService.monthly(s), Long::sum);
            }
        }
        Map<String, Long> sums = new LinkedHashMap<>();
        hist.values().forEach(t -> t.expenseByCategory().forEach((k, v) -> sums.merge(k, v, Long::sum)));
        Map<String, Long> existing = alertSettings.settings(userId).budgets();
        List<Map<String, Object>> rows = new ArrayList<>();
        long totalSuggested = 0;
        for (var e : SpendingQueryHelper.sortDesc(sums).entrySet()) {
            if (p.categoryId() != null && !p.categoryId().equals(e.getKey())) {
                continue;
            }
            long avg = Math.round(e.getValue() / (double) monthsWithData);
            long fixedPart = fixed.getOrDefault(e.getKey(), 0L);
            long suggested;
            String reason;
            if (ESSENTIAL.contains(e.getKey())) {
                suggested = roundUp(Math.max(avg, fixedPart));
                reason = "Khoản thiết yếu / bắt buộc: giữ bằng mức trung bình";
            } else {
                // Phần linh hoạt giảm 15%, phần định kỳ cố định giữ nguyên
                long flexible = Math.max(0, avg - fixedPart);
                suggested = roundDown(fixedPart + Math.round(flexible * 0.85));
                reason = fixedPart > 0 ? "Giữ " + vnd(fixedPart) + " định kỳ cố định, giảm 15% phần chi linh hoạt" : "Giảm khoảng 15% so với trung bình 3 tháng";
            }
            totalSuggested += suggested;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("category", categories.name(e.getKey()));
            m.put("average3m", vnd(avg));
            m.put("fixedRecurring", vnd(fixedPart));
            m.put("suggestedLimit", vnd(suggested));
            m.put("currentBudget", existing.containsKey(e.getKey()) ? vnd(existing.get(e.getKey())) : null);
            m.put("reason", reason);
            rows.add(m);
        }
        long avgIncome = query.averageIncome(userId, current, 3);
        data.put("basedOn", monthsWithData + " tháng gần nhất đã trọn (" + current.minusMonths(monthsWithData) + " → " + current.minusMonths(1) + ")");
        data.put("averageIncome", vnd(avgIncome));
        data.put("suggestions", rows);
        data.put("totalSuggested", vnd(totalSuggested));
        data.put("howToApply", "Người dùng tự xác nhận ngân sách ở màn Cài đặt cảnh báo (trợ lý không tự lưu).");
        return new ToolResult("budget_suggestion", data, source("Chi tiêu " + monthsWithData + " tháng gần nhất", rows.size() + " danh mục"));
    }

    private static long roundDown(long v) {
        return Math.max(0, v / 100_000 * 100_000);
    }

    private static long roundUp(long v) {
        return (v + 99_999) / 100_000 * 100_000;
    }

    // ---------- savings_potential (F18) ----------
    @Transactional(readOnly = true)
    public ToolResult savings(String userId) {
        YearMonth current = Times.thisMonth(clock);
        Map<YearMonth, SpendingQuery.Totals> hist = query.monthly(userId, current.minusMonths(1), 3, null);
        List<SpendingQuery.Totals> withData = hist.values().stream().filter(t -> t.income() > 0 || t.expense() > 0).toList();
        Map<String, Object> data = new LinkedHashMap<>();
        if (withData.isEmpty()) {
            data.put("insufficient", "Chưa có giao dịch trong 3 tháng gần nhất để tính khả năng tiết kiệm.");
            return new ToolResult("savings_potential", data, source("Thu chi 3 tháng", "0 tháng có dữ liệu"));
        }
        long income = Math.round(withData.stream().mapToLong(SpendingQuery.Totals::income).average().orElse(0));
        long expense = Math.round(withData.stream().mapToLong(SpendingQuery.Totals::expense).average().orElse(0));
        Map<String, Long> discretionary = new LinkedHashMap<>();
        for (SpendingQuery.Totals t : withData) {
            t.expenseByCategory().forEach((k, v) -> {
                if (DISCRETIONARY.contains(k)) {
                    discretionary.merge(k, v, Long::sum);
                }
            });
        }
        long discAvg = Math.round(discretionary.values().stream().mapToLong(Long::longValue).sum() / (double) withData.size());
        long extra = Math.round(discAvg * 0.2);
        data.put("months", withData.size());
        data.put("averageIncome", vnd(income));
        data.put("averageExpense", vnd(expense));
        data.put("currentSavingPerMonth", vnd(income - expense));
        data.put("savingRatePercent", income == 0 ? null : Money.pct(income - expense, income));
        data.put("discretionarySpending", vnd(discAvg));
        data.put("extraIfCut20PercentDiscretionary", vnd(extra));
        data.put("potentialSavingPerMonth", vnd(income - expense + extra));
        data.put("formula", "tiết kiệm = thu nhập TB − chi tiêu TB (" + withData.size() + " tháng gần nhất đã trọn); tiềm năng = tiết kiệm + 20% chi linh hoạt (ăn uống, mua sắm, giải trí)");
        if (income == 0) {
            data.put("warning", "Chưa ghi nhận thu nhập; không tính được tỷ lệ tiết kiệm.");
        }
        return new ToolResult("savings_potential", data, source("Thu chi " + withData.size() + " tháng gần nhất", "Thu nhập và chi tiêu trung bình"));
    }

    // ---------- cut_spending (F19) ----------
    @Transactional(readOnly = true)
    public ToolResult cutSpending(String userId) {
        YearMonth current = Times.thisMonth(clock);
        Map<YearMonth, SpendingQuery.Totals> hist = query.monthly(userId, current.minusMonths(1), 4, null);
        List<YearMonth> months = new ArrayList<>(hist.keySet());
        YearMonth last = months.get(months.size() - 1);
        SpendingQuery.Totals lastT = hist.get(last);
        List<Map<String, Object>> suggestions = new ArrayList<>();
        for (var e : lastT.expenseByCategory().entrySet()) {
            if (ESSENTIAL.contains(e.getKey())) {
                continue;
            }
            long sum = 0;
            int n = 0;
            for (int i = 0; i < months.size() - 1; i++) {
                SpendingQuery.Totals t = hist.get(months.get(i));
                if (t.expense() > 0) {
                    sum += t.expenseByCategory().getOrDefault(e.getKey(), 0L);
                    n++;
                }
            }
            if (n == 0) {
                continue;
            }
            long avg = Math.round(sum / (double) n);
            if (avg > 0 && e.getValue() > avg * 1.15 && e.getValue() - avg >= 200_000) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("kind", "tăng so với trung bình");
                m.put("category", categories.name(e.getKey()));
                m.put("lastMonth", vnd(e.getValue()));
                m.put("average", vnd(avg));
                m.put("estimatedSaving", vnd(e.getValue() - avg));
                m.put("basis", categories.name(e.getKey()) + " tháng " + last.getMonthValue() + " cao hơn trung bình " + n + " tháng trước đó");
                suggestions.add(m);
            }
        }
        List<RecurringStream> ent = streams.findByUserId(userId).stream()
                .filter(s -> "active".equals(s.getStatus()) && "cat_ent".equals(s.getCategoryId())).toList();
        if (ent.size() >= 2) {
            RecurringStream cheapest = ent.stream().min((a, b) -> Long.compare(RecurringService.monthly(a), RecurringService.monthly(b))).get();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", "đăng ký dịch vụ trùng loại");
            m.put("services", ent.stream().map(s -> s.getMerchantName() + " (" + vnd(RecurringService.monthly(s)) + "/tháng)").toList());
            m.put("estimatedSaving", vnd(RecurringService.monthly(cheapest)));
            m.put("basis", "Đang trả " + ent.size() + " dịch vụ giải trí định kỳ; bỏ bớt 1 dịch vụ ít dùng nhất");
            suggestions.add(m);
        }
        Map<String, Long> discretionary = SpendingQueryHelper.sortDesc(lastT.expenseByCategory());
        if (suggestions.size() < 3) {
            for (var e : discretionary.entrySet()) {
                if (suggestions.size() >= 3) {
                    break;
                }
                if (DISCRETIONARY.contains(e.getKey()) && suggestions.stream().noneMatch(s -> categories.name(e.getKey()).equals(s.get("category")))) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("kind", "khoản chi linh hoạt lớn");
                    m.put("category", categories.name(e.getKey()));
                    m.put("lastMonth", vnd(e.getValue()));
                    m.put("estimatedSaving", vnd(Math.round(e.getValue() * 0.1 / 1000.0) * 1000));
                    m.put("basis", "Giảm 10% " + categories.name(e.getKey()).toLowerCase() + " (khoản không bắt buộc)");
                    suggestions.add(m);
                }
            }
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("analysedMonth", last.toString());
        data.put("suggestions", suggestions.stream().limit(3).toList());
        data.put("excluded", "Không gợi ý cắt các khoản bắt buộc: trả nợ, hóa đơn tiện ích, sức khỏe, giáo dục.");
        return new ToolResult("cut_spending", data, source("Chi tiêu " + last.getMonthValue() + "/" + last.getYear(), Math.min(3, suggestions.size()) + " gợi ý"));
    }

    // ---------- debts_overview (F22) ----------
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public ToolResult debtsOverview(String userId) {
        Map<String, Object> o = debts.overview(userId);
        Map<String, Object> s = (Map<String, Object>) o.get("summary");
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> d : (List<Map<String, Object>>) o.get("debts")) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", d.get("name"));
            m.put("lender", d.get("lender"));
            m.put("status", "paid_off".equals(d.get("status")) ? "đã trả xong" : "đang trả");
            m.put("remaining", vnd(((Number) d.get("remaining")).longValue()));
            m.put("paidPercent", d.get("paidPercent"));
            m.put("interestRatePerYear", d.get("interestRate") + "%");
            m.put("monthlyPayment", d.get("monthlyPayment") == null ? null : vnd(((Number) d.get("monthlyPayment")).longValue()));
            m.put("nextDueDate", d.get("nextDueDate") == null ? null : Times.vnDate(LocalDate.parse(d.get("nextDueDate").toString())));
            m.put("expectedPayoff", d.get("expectedPayoffDate"));
            list.add(m);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("totalRemaining", vnd(((Number) s.get("remaining")).longValue()));
        data.put("paidPercent", s.get("paidPercent"));
        data.put("averageInterestRate", s.get("averageInterestRate") + "%/năm");
        data.put("monthlyMinimum", vnd(((Number) s.get("monthlyMinimum")).longValue()));
        data.put("debts", list);
        if (list.isEmpty()) {
            data.put("empty", "Người dùng chưa có khoản nợ nào.");
        }
        return new ToolResult("debts_overview", data, source("Khoản nợ", list.size() + " khoản nợ"));
    }

    // ---------- debt_strategy (F23) ----------
    @SuppressWarnings("unchecked")
    public ToolResult debtStrategy(String userId, Long extraMonthly) {
        Map<String, Object> body = new LinkedHashMap<>();
        if (extraMonthly != null) {
            body.put("extraMonthly", extraMonthly);
        }
        Map<String, Object> r = debts.compare(userId, body, false);
        Map<String, Object> data = new LinkedHashMap<>();
        Map<String, Object> summary = (Map<String, Object>) r.get("summary");
        Map<String, Object> base = (Map<String, Object>) r.get("baseline");
        data.put("totalRemaining", vnd(((Number) summary.get("totalRemaining")).longValue()));
        data.put("monthlyMinimum", vnd(((Number) summary.get("monthlyMinimum")).longValue()));
        data.put("extraMonthly", vnd(((Number) summary.get("extraMonthly")).longValue()));
        data.put("keepCurrent", Map.of("months", base.get("months"), "totalInterest", vnd(((Number) base.get("totalInterest")).longValue())));
        List<Map<String, Object>> list = new ArrayList<>();
        Map<String, String> names = new LinkedHashMap<>();
        debts.active(userId).forEach(d -> names.put(d.getId(), d.getName()));
        for (Map<String, Object> s : (List<Map<String, Object>>) r.get("strategies")) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("strategy", s.get("label") + " — " + s.get("description"));
            m.put("months", s.get("months"));
            m.put("totalInterest", vnd(((Number) s.get("totalInterest")).longValue()));
            m.put("interestSavedVsKeepCurrent", vnd(((Number) s.get("interestSaved")).longValue()));
            m.put("payoffOrder", ((List<String>) s.get("order")).stream().map(names::get).toList());
            m.put("recommended", s.get("recommended"));
            list.add(m);
        }
        data.put("strategies", list);
        data.put("note", "Số liệu do bộ mô phỏng của hệ thống tính với lãi suất cố định.");
        return new ToolResult("debt_strategy", data, source("Mô phỏng trả nợ", "Snowball và Avalanche"));
    }

    // ---------- forecast (F28) ----------
    public ToolResult forecast(String userId) {
        YearMonth next = Times.thisMonth(clock).plusMonths(1);
        Map<String, Object> data = new LinkedHashMap<>();
        try {
            ForecastService.Forecast f = forecast.compute(userId, next);
            data.put("month", next.getMonthValue() + "/" + next.getYear());
            data.put("expectedSpending", vnd(f.expectedSpending()));
            data.put("expectedIncome", vnd(f.expectedIncome()));
            data.put("expectedSaving", vnd(f.expectedIncome() - f.expectedSpending()));
            List<Map<String, Object>> cats = new ArrayList<>();
            f.byCategory().forEach((k, v) -> {
                long avg = f.average3m().getOrDefault(k, 0L);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("category", categories.name(k));
                m.put("forecast", vnd(v));
                m.put("average3m", vnd(avg));
                m.put("changePercent", Money.changePct(v, avg));
                cats.add(m);
            });
            data.put("byCategory", cats);
            data.put("balanceNow", vnd(bank.totalBalance(userId)));
            data.put("method", "Trung bình động có trọng số 3 tháng gần nhất + các khoản định kỳ dự kiến");
            data.put("disclaimer", ForecastService.DISCLAIMER);
        } catch (ApiException e) {
            data.put("insufficient", e.getMessage());
        }
        return new ToolResult("forecast", data, source("Dự báo chi tiêu", "Tháng " + next.getMonthValue() + "/" + next.getYear()));
    }

    // ---------- finance_health (F24, F25) ----------
    @SuppressWarnings("unchecked")
    public ToolResult financeHealth(String userId) {
        Map<String, Object> h = health.health(userId);
        Map<String, Object> nw = (Map<String, Object>) h.get("netWorth");
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("assets", vnd(((Number) nw.get("assets")).longValue()));
        data.put("liabilities", vnd(((Number) nw.get("liabilities")).longValue()));
        data.put("netWorth", vnd(((Number) nw.get("value")).longValue()));
        data.put("netWorthFormula", "tài sản (số dư tài khoản) − nợ còn lại");
        Map<String, Object> dti = (Map<String, Object>) h.get("dti");
        if (dti == null) {
            data.put("dti", h.get("dtiReason"));
        } else {
            data.put("dtiPercent", dti.get("ratio"));
            data.put("monthlyDebtPayment", vnd(((Number) dti.get("monthlyDebtPayment")).longValue()));
            data.put("monthlyIncomeAvg3m", vnd(((Number) dti.get("monthlyIncome")).longValue()));
            data.put("dtiAssessment", dti.get("message"));
        }
        return new ToolResult("finance_health", data, source("Sức khỏe tài chính", "Net Worth và DTI"));
    }

    /** Ngữ cảnh "Hỏi AI về giao dịch này" (CHAT-02 context.type = transaction). */
    @Transactional(readOnly = true)
    public Map<String, Object> transactionContext(String userId, String transactionId) {
        return txns.findByIdAndUserId(transactionId, userId).map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("merchant", t.getMerchantName());
            m.put("description", t.getDescription());
            m.put("amount", vnd(t.getAmount()));
            m.put("date", Times.vnDate(t.getDate()));
            m.put("category", categories.name(t.getCategoryId()));
            m.put("status", "posted".equals(t.getStatus()) ? "đã ghi sổ" : "đang xử lý");
            m.put("note", t.getNote());
            m.put("recurring", t.isRecurring());
            long count = txns.findByUserIdAndMerchantKey(userId, t.getMerchantKey()).size();
            m.put("timesAtThisMerchant", count);
            return m;
        }).orElse(null);
    }

    /** Tiện ích sắp xếp dùng chung. */
    static final class SpendingQueryHelper {
        static Map<String, Long> sortDesc(Map<String, Long> m) {
            Map<String, Long> out = new LinkedHashMap<>();
            m.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue(), a.getValue())).forEach(e -> out.put(e.getKey(), e.getValue()));
            return out;
        }
    }

    @SuppressWarnings("unused")
    private static boolean isTransfer(Txn t) {
        return Category.TRANSFER.equals(t.getCategoryId());
    }
}
