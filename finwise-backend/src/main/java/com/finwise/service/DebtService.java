package com.finwise.service;

import com.finwise.common.ApiException;
import com.finwise.common.Body;
import com.finwise.common.Checks;
import com.finwise.common.Csv;
import com.finwise.common.ErrorCode;
import com.finwise.common.Lang;
import com.finwise.common.Money;
import com.finwise.common.Times;
import com.finwise.entity.BankConnection;
import com.finwise.entity.Debt;
import com.finwise.entity.DebtPayment;
import com.finwise.entity.DebtStrategy;
import com.finwise.plaid.PlaidClient;
import com.finwise.plaid.PlaidException;
import com.finwise.plaid.PlaidModels.PlaidLiability;
import com.finwise.repo.BankConnectionRepo;
import com.finwise.repo.DebtPaymentRepo;
import com.finwise.repo.DebtRepo;
import com.finwise.repo.DebtStrategyRepo;
import com.finwise.service.debt.Amortization;
import com.finwise.service.debt.StrategySimulator;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** M5 — DebtService, LiabilitySyncService, chiến lược trả nợ (DEBT-01 … DEBT-12). */
@Slf4j
@Service
public class DebtService {

    public static final Set<String> TYPES = Set.of("credit_card", "personal_loan", "student_loan", "mortgage", "car_loan", "other");
    private static final Set<String> PLAID_EDITABLE = Set.of("note", "paymentDay");

    private final DebtRepo debts;
    private final DebtPaymentRepo payments;
    private final DebtStrategyRepo strategies;
    private final BankConnectionRepo connections;
    private final PlaidClient plaid;
    private final SyncService sync;
    private final BankService bank;
    private final CurrencyConverter fx;
    private final AiNarration narration;
    private final DashboardCache dashboardCache;
    private final AuditService audit;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public DebtService(DebtRepo debts, DebtPaymentRepo payments, DebtStrategyRepo strategies, BankConnectionRepo connections,
                       PlaidClient plaid, SyncService sync, BankService bank, CurrencyConverter fx, AiNarration narration,
                       DashboardCache dashboardCache, AuditService audit, JdbcTemplate jdbc, Clock clock) {
        this.debts = debts;
        this.payments = payments;
        this.strategies = strategies;
        this.connections = connections;
        this.plaid = plaid;
        this.sync = sync;
        this.bank = bank;
        this.fx = fx;
        this.narration = narration;
        this.dashboardCache = dashboardCache;
        this.audit = audit;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @PostConstruct
    void registerHook() {
        bank.setLiabilityHook(userId -> {
            try {
                syncLiabilities(userId);
            } catch (Exception e) {
                log.debug("Đồng bộ liabilities lỗi: {}", e.getMessage());
            }
        });
    }

    /** Lần kết nối đầu: nhập khoản nợ từ /liabilities/get. */
    @EventListener
    public void onSync(SyncCompletedEvent e) {
        if (e.initial()) {
            try {
                syncLiabilities(e.userId());
            } catch (Exception ex) {
                log.debug("Không đồng bộ được liabilities: {}", ex.getMessage());
            }
        }
    }

    LocalDate today() {
        return Times.today(clock);
    }

    // ---------- Tính toán dẫn xuất ----------

    public LocalDate nextDueDate(Debt d) {
        if (!d.active() || d.remaining() <= 0) {
            return null;
        }
        LocalDate today = today();
        if (d.getNextDueOverride() != null && !d.getNextDueOverride().isBefore(today)) {
            return d.getNextDueOverride();
        }
        Integer day = null;
        if (d.getPaymentDay() != null) {
            day = d.getPaymentDay();
        } else if (d.getStartDate() != null) {
            day = d.getStartDate().getDayOfMonth();
        } else if (d.getNextDueOverride() != null) {
            day = d.getNextDueOverride().getDayOfMonth();
        }
        if (day == null) {
            return null;
        }
        LocalDate candidate = Times.dayOf(YearMonth.from(today), day);
        return candidate.isBefore(today) ? Times.dayOf(YearMonth.from(today).plusMonths(1), day) : candidate;
    }

    /** Mức trả hằng tháng hiệu lực (mức đã khai báo, hoặc 3% dư nợ, luôn lớn hơn lãi tháng). */
    long effectivePayment(Debt d) {
        long remaining = d.remaining();
        long min = Amortization.monthlyInterest(remaining, d.getInterestRate()) + Math.max(remaining / 100, 1);
        long declared = d.getMonthlyPayment() == null ? 0 : d.getMonthlyPayment();
        if (declared <= 0) {
            declared = Math.max(Math.round(remaining * 0.03 / 1000.0) * 1000, 100_000);
        }
        return Math.max(declared, min);
    }

    Integer remainingTerms(Debt d) {
        long remaining = d.remaining();
        if (remaining <= 0) {
            return 0;
        }
        if (d.getMonthlyPayment() != null && d.getMonthlyPayment() > 0) {
            try {
                return Amortization.schedule(remaining, d.getInterestRate(), d.getMonthlyPayment(), null).months();
            } catch (Amortization.PaymentTooLow e) {
                return null;
            }
        }
        if (d.getTermMonths() != null && d.getStartDate() != null) {
            long elapsed = ChronoUnit.MONTHS.between(YearMonth.from(d.getStartDate()), YearMonth.from(today()));
            return (int) Math.max(1, d.getTermMonths() - elapsed);
        }
        return null;
    }

    LocalDate expectedPayoff(Debt d) {
        Integer terms = remainingTerms(d);
        LocalDate next = nextDueDate(d);
        if (terms == null || next == null || terms <= 0) {
            return null;
        }
        return Amortization.addMonths(next, terms - 1);
    }

    public Map<String, Object> view(Debt d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("name", d.getName());
        m.put("type", d.getType());
        m.put("lender", d.getLender());
        m.put("source", d.getSource());
        m.put("status", d.getStatus());
        m.put("principal", d.getPrincipal());
        m.put("paidAmount", d.getPaidAmount());
        m.put("remaining", d.remaining());
        m.put("paidPercent", d.getPrincipal() == 0 ? 0.0 : Money.pct(d.getPaidAmount(), d.getPrincipal()));
        m.put("interestRate", d.getInterestRate());
        m.put("startDate", d.getStartDate() == null ? null : d.getStartDate().toString());
        m.put("termMonths", d.getTermMonths());
        m.put("remainingTerms", remainingTerms(d));
        m.put("monthlyPayment", d.getMonthlyPayment());
        m.put("paymentDay", d.getPaymentDay());
        LocalDate next = nextDueDate(d);
        m.put("nextDueDate", next == null ? null : next.toString());
        m.put("daysUntilDue", next == null ? null : ChronoUnit.DAYS.between(today(), next));
        LocalDate payoff = expectedPayoff(d);
        m.put("expectedPayoffDate", payoff == null ? null : payoff.toString());
        m.put("note", d.getNote());
        m.put("createdAt", d.getCreatedAt());
        return m;
    }

    // ---------- DEBT-01 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> overview(String userId) {
        List<Debt> all = debts.findByUserIdOrderByCreatedAt(userId);
        List<Debt> active = all.stream().filter(Debt::active).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("summary", summary(all));
        List<Map<String, Object>> list = new ArrayList<>();
        all.stream().sorted(Comparator.comparing((Debt d) -> !d.active()).thenComparing(Debt::getCreatedAt))
                .forEach(d -> list.add(view(d)));
        out.put("debts", list);
        out.put("upcoming", upcoming(active, 30));
        return out;
    }

    public Map<String, Object> summary(List<Debt> all) {
        List<Debt> active = all.stream().filter(Debt::active).toList();
        long remaining = active.stream().mapToLong(Debt::remaining).sum();
        long paid = all.stream().mapToLong(Debt::getPaidAmount).sum();
        long principal = all.stream().mapToLong(Debt::getPrincipal).sum();
        double weighted = remaining == 0 ? 0 : active.stream().mapToDouble(d -> d.remaining() * d.getInterestRate()).sum() / remaining;
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("remaining", remaining);
        s.put("paidAmount", paid);
        s.put("totalPrincipal", principal);
        s.put("paidPercent", principal == 0 ? 0.0 : Money.pct(paid, principal));
        s.put("averageInterestRate", Money.round1(weighted));
        s.put("monthlyMinimum", active.stream().mapToLong(d -> d.getMonthlyPayment() == null ? 0 : d.getMonthlyPayment()).sum());
        s.put("activeCount", active.size());
        return s;
    }

    public List<Map<String, Object>> upcoming(List<Debt> active, int days) {
        LocalDate limit = today().plusDays(days);
        List<Map<String, Object>> out = new ArrayList<>();
        active.stream()
                .map(d -> new java.util.AbstractMap.SimpleEntry<>(d, nextDueDate(d)))
                .filter(e -> e.getValue() != null && !e.getValue().isAfter(limit))
                .sorted(Map.Entry.comparingByValue())
                .forEach(e -> {
                    Debt d = e.getKey();
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("debtId", d.getId());
                    m.put("name", d.getName());
                    m.put("amount", Math.min(d.getMonthlyPayment() == null ? d.remaining() : d.getMonthlyPayment(), d.remaining()));
                    m.put("dueDate", e.getValue().toString());
                    out.add(m);
                });
        return out;
    }

    @Transactional(readOnly = true)
    public List<Debt> active(String userId) {
        return debts.findByUserIdAndStatus(userId, "active");
    }

    @Transactional(readOnly = true)
    public List<Debt> all(String userId) {
        return debts.findByUserIdOrderByCreatedAt(userId);
    }

    // ---------- DEBT-02 ----------
    @Transactional
    public Map<String, Object> create(String userId, Map<String, Object> raw) {
        Checks c = new Checks();
        Body b = new Body(raw, c);
        String name = b.str("name");
        String type = b.str("type");
        String lender = b.str("lender");
        Long principal = b.lng("principal");
        Long paid = b.lng("paidAmount");
        Double rate = b.dbl("interestRate");
        c.required("name", name);
        c.required("type", type);
        c.required("lender", lender);
        c.required("principal", principal);
        c.required("paidAmount", paid);
        c.required("interestRate", rate);
        Debt d = new Debt();
        d.setUserId(userId);
        d.setSource("manual");
        applyFields(d, b, c, true);
        c.throwIfAny();
        if (d.getMonthlyPayment() == null && d.getTermMonths() != null) {
            int left = remainingFromTerm(d);
            d.setMonthlyPayment(Amortization.annuityPayment(d.remaining(), d.getInterestRate(), left));
        }
        d.setStatus(d.remaining() == 0 ? "paid_off" : "active");
        d.setCreatedAt(clock.instant());
        d.setUpdatedAt(clock.instant());
        debts.save(d);
        dashboardCache.evict(userId);
        audit.info(userId, "debt.created", "Thêm khoản nợ " + d.getName());
        Map<String, Object> preview = new LinkedHashMap<>();
        preview.put("monthlyInterestEstimate", Amortization.monthlyInterest(d.remaining(), d.getInterestRate()));
        LocalDate payoff = expectedPayoff(d);
        preview.put("expectedPayoffDate", payoff == null ? null : payoff.toString());
        return Map.of("debt", view(d), "preview", preview);
    }

    private int remainingFromTerm(Debt d) {
        if (d.getStartDate() == null) {
            return d.getTermMonths();
        }
        long elapsed = ChronoUnit.MONTHS.between(YearMonth.from(d.getStartDate()), YearMonth.from(today()));
        return (int) Math.max(1, d.getTermMonths() - elapsed);
    }

    /** Áp các trường có trong body và kiểm tra phạm vi. */
    private void applyFields(Debt d, Body b, Checks c, boolean create) {
        if (b.has("name")) {
            String v = b.str("name");
            if (v == null) {
                c.required("name", null);
            } else {
                c.maxLength("name", v, 200);
                d.setName(v);
            }
        }
        if (b.has("type")) {
            String v = b.str("type");
            if (v == null || !TYPES.contains(v)) {
                c.outOfRange("type", "Loại nợ không hợp lệ", "Invalid debt type");
            } else {
                d.setType(v);
            }
        }
        if (b.has("lender")) {
            String v = b.str("lender");
            if (v == null) {
                c.required("lender", null);
            } else {
                c.maxLength("lender", v, 200);
                d.setLender(v);
            }
        }
        if (b.has("principal")) {
            Long v = b.lng("principal");
            if (v != null && v <= 0) {
                c.outOfRange("principal", "Số tiền vay phải lớn hơn 0", "principal must be > 0");
            } else if (v != null) {
                d.setPrincipal(v);
            }
        }
        if (b.has("paidAmount")) {
            Long v = b.lng("paidAmount");
            if (v != null && v < 0) {
                c.outOfRange("paidAmount", "Số tiền đã trả không được âm", "paidAmount must be ≥ 0");
            } else if (v != null) {
                d.setPaidAmount(v);
            }
        }
        if (b.has("interestRate")) {
            Double v = b.dbl("interestRate");
            if (v != null) {
                c.range("interestRate", v, 0, 100);
                d.setInterestRate(v);
            }
        }
        if (b.has("startDate")) {
            d.setStartDate(b.date("startDate"));
        }
        if (b.has("termMonths")) {
            Integer v = b.intg("termMonths");
            c.range("termMonths", v, 1, 600);
            d.setTermMonths(v);
        }
        if (b.has("monthlyPayment")) {
            Long v = b.lng("monthlyPayment");
            if (v != null && v <= 0) {
                c.outOfRange("monthlyPayment", "Số tiền trả hằng tháng phải lớn hơn 0", "monthlyPayment must be > 0");
            } else {
                d.setMonthlyPayment(v);
            }
        }
        if (b.has("paymentDay")) {
            Integer v = b.intg("paymentDay");
            c.range("paymentDay", v, 1, 31);
            d.setPaymentDay(v);
        }
        if (b.has("note")) {
            String v = b.str("note");
            c.maxLength("note", v, 500);
            d.setNote(v);
        }
        if (!c.has("paidAmount") && !c.has("principal") && d.getPaidAmount() > d.getPrincipal() && d.getPrincipal() > 0) {
            c.outOfRange("paidAmount", "Số tiền đã trả không được lớn hơn số tiền vay", "paidAmount must not exceed principal");
        }
    }

    Debt owned(String userId, String id) {
        return debts.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
    }

    // ---------- DEBT-03 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> detail(String userId, String id) {
        Debt d = owned(userId, id);
        Map<String, Object> progress = new LinkedHashMap<>();
        progress.put("remaining", d.remaining());
        progress.put("paidPercent", d.getPrincipal() == 0 ? 0.0 : Money.pct(d.getPaidAmount(), d.getPrincipal()));
        progress.put("remainingTerms", remainingTerms(d));
        LocalDate payoff = expectedPayoff(d);
        progress.put("expectedPayoffDate", payoff == null ? null : payoff.toString());
        List<DebtPayment> history = payments.findTop24ByDebtIdOrderByDateDescCreatedAtDesc(d.getId());
        List<Map<String, Object>> paymentViews = history.stream().map(DebtService::paymentView).toList();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("debt", view(d));
        out.put("progress", progress);
        out.put("balanceChart", balanceChart(d));
        out.put("payments", paymentViews);
        return out;
    }

    static Map<String, Object> paymentView(DebtPayment p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("date", p.getDate().toString());
        m.put("amount", p.getAmount());
        m.put("principalPart", p.getPrincipalPart());
        m.put("interestPart", p.getInterestPart());
        m.put("balanceAfter", p.getBalanceAfter());
        m.put("source", p.getSource());
        m.put("note", p.getNote());
        return m;
    }

    /** Dư nợ kế hoạch (theo lịch trả đều từ ngày bắt đầu) so với thực tế (theo lịch sử thanh toán). */
    List<Map<String, Object>> balanceChart(Debt d) {
        YearMonth now = YearMonth.from(today());
        long monthly = effectivePayment(d);
        List<DebtPayment> history = payments.findByDebtIdOrderByDateAscCreatedAtAsc(d.getId());
        // Kế hoạch: từ ngày bắt đầu, trả đều mỗi tháng
        Map<YearMonth, Long> planned = new LinkedHashMap<>();
        YearMonth start = d.getStartDate() != null ? YearMonth.from(d.getStartDate()) : now.minusMonths(6);
        long b = d.getStartDate() != null ? d.getPrincipal() : d.remaining();
        long planPay = d.getMonthlyPayment() != null && d.getMonthlyPayment() > 0 ? d.getMonthlyPayment() : monthly;
        YearMonth ym = start;
        for (int i = 0; i < Amortization.MAX_MONTHS && ym.isBefore(now.plusMonths(13)); i++) {
            planned.put(ym, b);
            if (b > 0) {
                long interest = Amortization.monthlyInterest(b, d.getInterestRate());
                b = Math.max(0, b - Math.max(0, planPay - interest));
            }
            ym = ym.plusMonths(1);
        }
        YearMonth from = now.minusMonths(6).isBefore(start) ? start : now.minusMonths(6);
        List<Map<String, Object>> out = new ArrayList<>();
        for (YearMonth m = from; !m.isAfter(now.plusMonths(6)); m = m.plusMonths(1)) {
            Long plan = planned.get(m);
            Long actual = null;
            if (m.isBefore(now)) {
                LocalDate end = m.atEndOfMonth();
                DebtPayment last = null;
                for (DebtPayment p : history) {
                    if (!p.getDate().isAfter(end)) {
                        last = p;
                    }
                }
                actual = last != null ? last.getBalanceAfter() : plan;
            }
            if (plan == null && actual == null) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("month", m.toString());
            row.put("planned", plan);
            row.put("actual", actual);
            out.add(row);
            if (plan != null && plan == 0 && m.isAfter(now)) {
                break;
            }
        }
        return out;
    }

    // ---------- DEBT-04 ----------
    @Transactional
    public Map<String, Object> update(String userId, String id, Map<String, Object> raw) {
        Debt d = owned(userId, id);
        Checks c = new Checks();
        Body b = new Body(raw, c);
        if ("plaid".equals(d.getSource())) {
            for (String key : raw.keySet()) {
                if (!PLAID_EDITABLE.contains(key)) {
                    c.add(key, "FIELD_READ_ONLY", Lang.t("Khoản nợ từ ngân hàng chỉ cho sửa ghi chú và ngày trả hằng kỳ",
                            "Bank-synced debts only allow note and paymentDay"));
                }
            }
        }
        for (String ro : List.of("id", "source", "status", "remaining", "createdAt")) {
            if (raw.containsKey(ro)) {
                c.add(ro, "FIELD_READ_ONLY", Lang.t("Trường chỉ đọc", "Read-only field"));
            }
        }
        c.throwIfAny();
        applyFields(d, b, c, false);
        c.throwIfAny();
        d.setStatus(d.remaining() == 0 ? "paid_off" : "active");
        d.setUpdatedAt(clock.instant());
        dashboardCache.evict(userId);
        return Map.of("debt", view(d));
    }

    // ---------- DEBT-05 ----------
    @Transactional
    public void delete(String userId, String id) {
        Debt d = owned(userId, id);
        if ("plaid".equals(d.getSource()) && d.getExternalId() != null) {
            jdbc.update("delete from dismissed_liabilities where user_id = ? and external_id = ?", userId, d.getExternalId());
            jdbc.update("insert into dismissed_liabilities (user_id, external_id) values (?, ?)", userId, d.getExternalId());
        }
        jdbc.update("delete from debt_payments where debt_id = ?", d.getId());
        debts.delete(d);
        debts.flush();
        if (debts.findByUserIdAndStatus(userId, "active").isEmpty()) {
            strategies.deleteById(userId);
            strategies.flush();
        }
        dashboardCache.evict(userId);
        audit.info(userId, "debt.deleted", "Xóa khoản nợ " + d.getName());
    }

    // ---------- DEBT-06 ----------
    @Transactional
    public Map<String, Object> pay(String userId, String id, Map<String, Object> raw) {
        Debt d = owned(userId, id);
        Checks c = new Checks();
        Body b = new Body(raw, c);
        Long amount = b.lng("amount");
        LocalDate date = b.date("date");
        String note = b.str("note");
        if (c.required("amount", amount) && amount <= 0) {
            c.outOfRange("amount", "Số tiền phải lớn hơn 0", "amount must be > 0");
        }
        c.maxLength("note", note, 500);
        c.throwIfAny();
        if (!d.active()) {
            throw new ApiException(ErrorCode.CONFLICT, Lang.t("Khoản nợ đã trả xong", "Debt already paid off"));
        }
        long remaining = d.remaining();
        long interest = Amortization.monthlyInterest(remaining, d.getInterestRate());
        if (amount > remaining + interest) {
            Map<String, Object> detail = Checks.detail("amount", "PAYMENT_EXCEEDS_BALANCE",
                    Lang.t("Số tiền tối đa là " + Money.vnd(remaining + interest), "Maximum is " + (remaining + interest)));
            detail.put("maximum", remaining + interest);
            throw new ApiException(ErrorCode.PAYMENT_EXCEEDS_BALANCE, null, List.of(detail));
        }
        long interestPart = Math.min(amount, interest);
        long principalPart = Math.min(amount - interestPart, remaining);
        DebtPayment p = new DebtPayment();
        p.setDebtId(d.getId());
        p.setUserId(userId);
        p.setDate(date == null ? today() : date);
        p.setAmount(amount);
        p.setPrincipalPart(principalPart);
        p.setInterestPart(amount - principalPart);
        p.setBalanceAfter(remaining - principalPart);
        p.setNote(note);
        p.setSource("manual");
        p.setCreatedAt(clock.instant());
        payments.save(p);
        d.setPaidAmount(d.getPaidAmount() + principalPart);
        if (d.remaining() == 0) {
            d.setStatus("paid_off");
        }
        d.setUpdatedAt(clock.instant());
        dashboardCache.evict(userId);
        return Map.of("payment", paymentView(p), "debt", view(d));
    }

    // ---------- DEBT-07 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> calculate(String userId, String id, Map<String, Object> raw) {
        Debt d = owned(userId, id);
        Checks c = new Checks();
        Body b = new Body(raw, c);
        Long balance = b.lng("currentBalance");
        Double rate = b.dbl("interestRate");
        Long payment = b.lng("monthlyPayment");
        boolean includeSchedule = Boolean.TRUE.equals(b.bool("includeSchedule"));
        c.range("interestRate", rate, 0, 100);
        if (balance != null && balance < 0) {
            c.outOfRange("currentBalance", "Dư nợ không được âm", "currentBalance must be ≥ 0");
        }
        c.throwIfAny();
        long bal = balance != null ? balance : d.remaining();
        double r = rate != null ? rate : d.getInterestRate();
        long pay = payment != null ? payment : effectivePayment(d);
        LocalDate first = nextDueDate(d) != null ? nextDueDate(d) : today().plusMonths(1);
        Amortization.Result result = schedule(bal, r, pay, first);
        List<Map<String, Object>> comparison = new ArrayList<>();
        long[] extras = {0, 500_000, 1_000_000};
        long bestSaved = -1;
        int bestIdx = 0;
        List<Amortization.Result> results = new ArrayList<>();
        for (long extra : extras) {
            results.add(schedule(bal, r, pay + extra, first));
        }
        for (int i = 0; i < extras.length; i++) {
            long saved = result.totalInterest() - results.get(i).totalInterest();
            if (saved > bestSaved) {
                bestSaved = saved;
                bestIdx = i;
            }
        }
        for (int i = 0; i < extras.length; i++) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("label", extras[i] == 0 ? "Mức hiện tại" : "Trả thêm " + Money.vnd(extras[i]));
            m.put("extraMonthly", extras[i]);
            m.put("monthlyPayment", pay + extras[i]);
            m.put("months", results.get(i).months());
            m.put("totalInterest", results.get(i).totalInterest());
            m.put("interestSaved", result.totalInterest() - results.get(i).totalInterest());
            m.put("recommended", i == bestIdx);
            comparison.add(m);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("months", result.months());
        res.put("totalInterest", result.totalInterest());
        res.put("totalPayment", result.totalPayment());
        res.put("payoffDate", result.payoffDate() == null ? null : result.payoffDate().toString());
        Map<String, Object> inputs = new LinkedHashMap<>();
        inputs.put("currentBalance", bal);
        inputs.put("interestRate", r);
        inputs.put("monthlyPayment", pay);
        inputs.put("firstPaymentDate", first.toString());
        List<Map<String, Object>> chart = new ArrayList<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Amortization.Row row : result.rows()) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("month", row.no());
            p.put("principal", row.principal());
            p.put("interest", row.interest());
            p.put("balance", row.balance());
            chart.add(p);
            if (includeSchedule) {
                Map<String, Object> s = new LinkedHashMap<>();
                s.put("no", row.no());
                s.put("date", row.date().toString());
                s.put("payment", row.payment());
                s.put("principal", row.principal());
                s.put("interest", row.interest());
                s.put("balance", row.balance());
                rows.add(s);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("inputs", inputs);
        out.put("result", res);
        out.put("comparison", comparison);
        out.put("breakdownChart", chart);
        if (includeSchedule) {
            out.put("schedule", rows);
        }
        out.put("disclaimer", "Kết quả chỉ là ước tính với lãi suất cố định, chưa gồm phí trả nợ trước hạn.");
        return out;
    }

    private static Amortization.Result schedule(long bal, double rate, long pay, LocalDate first) {
        try {
            return Amortization.schedule(bal, rate, pay, first);
        } catch (Amortization.PaymentTooLow e) {
            Map<String, Object> d = Checks.detail("monthlyPayment", "PAYMENT_TOO_LOW",
                    Lang.t("Số tiền trả hằng tháng phải lớn hơn " + Money.vnd(e.minimum() - 1) + " (tiền lãi tháng đầu)",
                            "Monthly payment must exceed the first month's interest"));
            d.put("minimum", e.minimum());
            throw new ApiException(ErrorCode.VALIDATION_ERROR, null, List.of(d));
        }
    }

    // ---------- DEBT-08 ----------
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> exportSchedule(String userId, String id, Long monthlyPayment) {
        Debt d = owned(userId, id);
        long pay = monthlyPayment != null ? monthlyPayment : effectivePayment(d);
        LocalDate first = nextDueDate(d) != null ? nextDueDate(d) : today().plusMonths(1);
        Amortization.Result r = schedule(d.remaining(), d.getInterestRate(), pay, first);
        Csv csv = new Csv().row("Kỳ", "Ngày", "Tiền trả", "Gốc", "Lãi", "Dư nợ");
        for (Amortization.Row row : r.rows()) {
            csv.row(row.no(), row.date().toString(), row.payment(), row.principal(), row.interest(), row.balance());
        }
        return csv.response("finwise-lich-tra-no-" + Times.today(clock) + ".csv");
    }

    // ---------- DEBT-09 ----------
    List<StrategySimulator.DebtInput> inputs(List<Debt> active) {
        return active.stream().filter(d -> d.remaining() > 0)
                .map(d -> new StrategySimulator.DebtInput(d.getId(), d.getName(), d.remaining(), d.getInterestRate(), effectivePayment(d)))
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> compare(String userId, Map<String, Object> raw, boolean withAdvice) {
        Checks c = new Checks();
        Body b = new Body(raw, c);
        Long extra = b.has("extraMonthly") ? b.lng("extraMonthly") : Long.valueOf(1_000_000);
        if (extra != null && extra < 0) {
            c.outOfRange("extraMonthly", "Số tiền trả thêm phải ≥ 0", "extraMonthly must be ≥ 0");
        }
        c.throwIfAny();
        long ex = extra == null ? 1_000_000 : extra;
        List<Debt> active = active(userId);
        List<StrategySimulator.DebtInput> in = inputs(active);
        if (in.size() < 2) {
            throw new ApiException(ErrorCode.INSUFFICIENT_DATA, Lang.t("Cần ít nhất 2 khoản nợ để so sánh chiến lược", "At least 2 debts are required"));
        }
        StrategySimulator.Sim baseline = simulate(in, 0, StrategySimulator.Mode.BASELINE);
        StrategySimulator.Sim snowball = simulate(in, ex, StrategySimulator.Mode.SNOWBALL);
        StrategySimulator.Sim avalanche = simulate(in, ex, StrategySimulator.Mode.AVALANCHE);
        boolean avalancheBest = avalanche.totalInterest() < snowball.totalInterest()
                || (avalanche.totalInterest() == snowball.totalInterest() && avalanche.months() <= snowball.months());
        Map<String, String> names = new LinkedHashMap<>();
        in.forEach(d -> names.put(d.id(), d.name()));
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalRemaining", in.stream().mapToLong(StrategySimulator.DebtInput::balance).sum());
        summary.put("monthlyMinimum", in.stream().mapToLong(StrategySimulator.DebtInput::minPayment).sum());
        summary.put("extraMonthly", ex);
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("months", baseline.months());
        base.put("totalInterest", baseline.totalInterest());
        List<Map<String, Object>> list = new ArrayList<>();
        list.add(strategyView("snowball", "Snowball", "Trả khoản nhỏ nhất trước", snowball, baseline, names, !avalancheBest));
        list.add(strategyView("avalanche", "Avalanche", "Trả lãi cao nhất trước", avalanche, baseline, names, avalancheBest));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("summary", summary);
        out.put("baseline", base);
        out.put("strategies", list);
        out.put("aiAdvice", withAdvice ? narration.debtStrategyAdvice(Map.of("summary", summary, "baseline", base, "strategies", list,
                "debts", in.stream().map(d -> Map.of("name", d.name(), "remaining", d.balance(), "interestRate", d.rate(),
                        "monthlyPayment", d.minPayment())).toList())).orElse(null) : null);
        return out;
    }

    private static StrategySimulator.Sim simulate(List<StrategySimulator.DebtInput> in, long extra, StrategySimulator.Mode mode) {
        try {
            return StrategySimulator.simulate(in, extra, mode);
        } catch (Amortization.PaymentTooLow e) {
            Map<String, Object> d = Checks.detail("extraMonthly", "PAYMENT_TOO_LOW",
                    Lang.t("Tổng tiền trả hằng tháng không đủ để trả hết nợ", "Total monthly payment is too low"));
            d.put("minimum", e.minimum());
            throw new ApiException(ErrorCode.VALIDATION_ERROR, null, List.of(d));
        }
    }

    private static Map<String, Object> strategyView(String key, String label, String desc, StrategySimulator.Sim s,
                                                    StrategySimulator.Sim baseline, Map<String, String> names, boolean recommended) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("label", label);
        m.put("description", desc);
        m.put("months", s.months());
        m.put("totalInterest", s.totalInterest());
        m.put("interestSaved", baseline.totalInterest() - s.totalInterest());
        m.put("monthsSaved", baseline.months() - s.months());
        m.put("firstPaidOff", s.order().isEmpty() ? null : names.get(s.order().get(0)));
        m.put("order", s.order());
        m.put("recommended", recommended);
        return m;
    }

    // ---------- DEBT-10 / DEBT-11 ----------
    @Transactional
    public Map<String, Object> applyStrategy(String userId, Map<String, Object> raw) {
        Checks c = new Checks();
        Body b = new Body(raw, c);
        String strategy = b.str("strategy");
        Long extra = b.lng("extraMonthly");
        if (c.required("strategy", strategy) && !List.of("snowball", "avalanche").contains(strategy)) {
            c.outOfRange("strategy", "strategy phải là snowball hoặc avalanche", "strategy must be snowball or avalanche");
        }
        if (extra != null && extra < 0) {
            c.outOfRange("extraMonthly", "Số tiền trả thêm phải ≥ 0", "extraMonthly must be ≥ 0");
        }
        c.throwIfAny();
        if (inputs(active(userId)).isEmpty()) {
            throw new ApiException(ErrorCode.INSUFFICIENT_DATA, Lang.t("Chưa có khoản nợ nào đang trả", "No active debts"));
        }
        DebtStrategy s = strategies.findById(userId).orElseGet(DebtStrategy::new);
        s.setUserId(userId);
        s.setStrategy(strategy);
        s.setExtraMonthly(extra == null ? 1_000_000 : extra);
        s.setAppliedAt(clock.instant());
        strategies.save(s);
        dashboardCache.evict(userId);
        return strategyState(userId, s);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> activeStrategy(String userId) {
        return strategies.findById(userId).map(s -> strategyState(userId, s)).orElse(null);
    }

    Map<String, Object> strategyState(String userId, DebtStrategy s) {
        List<StrategySimulator.DebtInput> in = inputs(active(userId));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("strategy", s.getStrategy());
        out.put("extraMonthly", s.getExtraMonthly());
        out.put("appliedAt", s.getAppliedAt());
        List<Map<String, Object>> roadmap = new ArrayList<>();
        if (!in.isEmpty()) {
            StrategySimulator.Sim sim = simulate(in, s.getExtraMonthly(),
                    "snowball".equals(s.getStrategy()) ? StrategySimulator.Mode.SNOWBALL : StrategySimulator.Mode.AVALANCHE);
            YearMonth now = YearMonth.from(today());
            Map<String, String> names = new LinkedHashMap<>();
            in.forEach(d -> names.put(d.id(), d.name()));
            Map<String, Long> mins = new LinkedHashMap<>();
            in.forEach(d -> mins.put(d.id(), d.minPayment()));
            for (String id : sim.order()) {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("debtId", id);
                r.put("name", names.get(id));
                r.put("payoffMonth", now.plusMonths(sim.payoffMonth().get(id)).toString());
                r.put("extraAllocated", sim.firstMonthExtra().getOrDefault(id, 0L));
                roadmap.add(r);
            }
            out.put("months", sim.months());
            out.put("totalInterest", sim.totalInterest());
        }
        out.put("roadmap", roadmap);
        return out;
    }

    // ---------- DEBT-12 ----------
    public Map<String, Object> syncLiabilities(String userId) {
        int created = 0;
        int updated = 0;
        int skipped = 0;
        List<Debt> touched = new ArrayList<>();
        for (BankConnection c : connections.connected(userId)) {
            if (c.getProducts() != null && !c.getProducts().contains("liabilities")) {
                continue;
            }
            List<PlaidLiability> list;
            try {
                list = plaid.liabilities(sync.accessToken(c));
            } catch (PlaidException e) {
                if (e.loginRequired()) {
                    sync.markError(c.getId(), e);
                }
                skipped++;
                continue;
            }
            for (PlaidLiability l : list) {
                Integer dismissed = jdbc.queryForObject("select count(*) from dismissed_liabilities where user_id = ? and external_id = ?",
                        Integer.class, userId, l.accountId());
                if (dismissed != null && dismissed > 0) {
                    skipped++;
                    continue;
                }
                Debt d = debts.findByUserIdAndExternalId(userId, l.accountId()).orElse(null);
                boolean isNew = d == null;
                if (isNew) {
                    d = new Debt();
                    d.setUserId(userId);
                    d.setSource("plaid");
                    d.setExternalId(l.accountId());
                    d.setCreatedAt(clock.instant());
                    d.setName(l.name());
                }
                long balance = fx.toVnd(l.balance(), l.currency());
                long principal;
                if ("credit".equals(l.kind())) {
                    // Thẻ tín dụng: "số tiền vay" = hạn mức, "đã trả" = phần hạn mức còn trống
                    principal = l.creditLimit() != null ? Math.max(fx.toVnd(l.creditLimit(), l.currency()), balance) : balance;
                } else {
                    principal = l.originalPrincipal() != null ? Math.max(fx.toVnd(l.originalPrincipal(), l.currency()), balance) : balance;
                }
                d.setType(switch (l.kind()) {
                    case "credit" -> "credit_card";
                    case "student" -> "student_loan";
                    case "mortgage" -> "mortgage";
                    default -> "other";
                });
                d.setLender(l.lender() != null ? l.lender() : c.getInstitutionName());
                d.setPrincipal(principal);
                d.setPaidAmount(principal - balance);
                d.setInterestRate(l.interestRate());
                d.setStartDate(l.originationDate());
                d.setTermMonths(l.termMonths());
                d.setMonthlyPayment(l.minimumPayment() == null ? null : fx.toVnd(l.minimumPayment(), l.currency()));
                d.setNextDueOverride(l.nextDueDate());
                if (d.getPaymentDay() == null && l.nextDueDate() != null) {
                    d.setPaymentDay(l.nextDueDate().getDayOfMonth());
                }
                d.setStatus(balance <= 0 ? "paid_off" : "active");
                d.setUpdatedAt(clock.instant());
                debts.save(d);
                touched.add(d);
                if (isNew) {
                    created++;
                } else {
                    updated++;
                }
            }
        }
        dashboardCache.evict(userId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("created", created);
        out.put("updated", updated);
        out.put("skipped", skipped);
        out.put("debts", touched.stream().map(this::view).toList());
        return out;
    }
}
