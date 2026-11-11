package com.finwise.service;

import com.finwise.common.ApiException;
import com.finwise.common.Checks;
import com.finwise.common.Csv;
import com.finwise.common.ErrorCode;
import com.finwise.common.Lang;
import com.finwise.common.PageMeta;
import com.finwise.common.Text;
import com.finwise.common.Times;
import com.finwise.entity.Account;
import com.finwise.entity.Category;
import com.finwise.entity.RecurringStream;
import com.finwise.entity.Txn;
import com.finwise.repo.AccountRepo;
import com.finwise.repo.RecurringStreamRepo;
import com.finwise.repo.TxnRepo;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** M3 — Tra cứu, lọc, sửa danh mục, tổng theo danh mục, định kỳ, xuất CSV. */
@Service
public class TransactionService {

    public static final int EXPORT_LIMIT = 50_000;

    /** Bộ lọc TX-01 / TX-06. */
    public record Filter(String q, List<String> accountIds, List<String> categoryIds, String type, LocalDate dateFrom,
                         LocalDate dateTo, Long amountMin, Long amountMax, String status, boolean spendingOnly) {

        /** Cùng bộ lọc nhưng áp quy tắc "chi tiêu thực": đã ghi sổ, bỏ chuyển khoản, chỉ tài khoản chi tiêu. */
        public Filter spending() {
            return new Filter(q, accountIds, categoryIds, type, dateFrom, dateTo, amountMin, amountMax, "posted", true);
        }
    }

    private final TxnRepo txns;
    private final AccountRepo accounts;
    private final RecurringStreamRepo streams;
    private final CategoryService categories;
    private final DashboardCache dashboardCache;
    private final SpendingQuery spendingQuery;
    private final Clock clock;

    public TransactionService(TxnRepo txns, AccountRepo accounts, RecurringStreamRepo streams, CategoryService categories,
                              DashboardCache dashboardCache, SpendingQuery spendingQuery, Clock clock) {
        this.spendingQuery = spendingQuery;
        this.txns = txns;
        this.accounts = accounts;
        this.streams = streams;
        this.categories = categories;
        this.dashboardCache = dashboardCache;
        this.clock = clock;
    }

    public static Filter filter(String q, List<String> accountId, List<String> categoryId, String type, String dateFrom,
                                String dateTo, Long amountMin, Long amountMax, String status) {
        return filter(q, accountId, categoryId, type, dateFrom, dateTo, amountMin, amountMax, status, null);
    }

    /** scope = "spending" → chỉ giao dịch đã ghi sổ, không phải chuyển khoản, thuộc tài khoản chi tiêu (cùng quy tắc TX-04). */
    public static Filter filter(String q, List<String> accountId, List<String> categoryId, String type, String dateFrom,
                                String dateTo, Long amountMin, Long amountMax, String status, String scope) {
        Checks c = new Checks();
        if (scope != null && !scope.isBlank() && !List.of("all", "spending").contains(scope)) {
            c.outOfRange("scope", "scope phải là all hoặc spending", "scope must be all or spending");
        }
        String t = type == null || type.isBlank() ? "all" : type;
        if (!List.of("all", "income", "expense").contains(t)) {
            c.outOfRange("type", "type phải là all, income hoặc expense", "type must be all, income or expense");
        }
        if (status != null && !status.isBlank() && !List.of("pending", "posted").contains(status)) {
            c.outOfRange("status", "status phải là pending hoặc posted", "status must be pending or posted");
        }
        if (amountMin != null && amountMin < 0) {
            c.outOfRange("amountMin", "amountMin phải ≥ 0", "amountMin must be ≥ 0");
        }
        if (amountMax != null && amountMax < 0) {
            c.outOfRange("amountMax", "amountMax phải ≥ 0", "amountMax must be ≥ 0");
        }
        c.throwIfAny();
        LocalDate from = Times.parseDate("dateFrom", dateFrom);
        LocalDate to = Times.parseDate("dateTo", dateTo);
        Filter f = new Filter(q == null || q.isBlank() ? null : q.trim(), clean(accountId), clean(categoryId), t, from, to,
                amountMin, amountMax, status == null || status.isBlank() ? null : status, false);
        return "spending".equals(scope) ? f.spending() : f;
    }

    private static List<String> clean(List<String> ids) {
        if (ids == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String s : ids) {
            for (String part : s.split(",")) {
                if (!part.isBlank()) {
                    out.add(part.trim());
                }
            }
        }
        return out;
    }

    Specification<Txn> spec(String userId, Filter f) {
        java.util.Set<String> spendingIds = f.spendingOnly() ? spendingQuery.spendingAccountIds(userId) : null;
        return (root, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(root.get("userId"), userId));
            if (spendingIds != null) {
                p.add(spendingIds.isEmpty() ? cb.disjunction() : root.get("accountId").in(spendingIds));
                p.add(cb.isFalse(root.get("isTransfer")));
            }
            if (!f.accountIds().isEmpty()) {
                p.add(root.get("accountId").in(f.accountIds()));
            }
            if (!f.categoryIds().isEmpty()) {
                p.add(root.get("categoryId").in(f.categoryIds()));
            }
            if ("income".equals(f.type())) {
                p.add(cb.greaterThan(root.get("amount"), 0L));
                p.add(cb.isFalse(root.get("isTransfer")));
            } else if ("expense".equals(f.type())) {
                p.add(cb.lessThan(root.get("amount"), 0L));
                p.add(cb.isFalse(root.get("isTransfer")));
            }
            if (f.dateFrom() != null) {
                p.add(cb.greaterThanOrEqualTo(root.get("date"), f.dateFrom()));
            }
            if (f.dateTo() != null) {
                p.add(cb.lessThanOrEqualTo(root.get("date"), f.dateTo()));
            }
            if (f.amountMin() != null) {
                p.add(cb.greaterThanOrEqualTo(cb.abs(root.get("amount")), f.amountMin()));
            }
            if (f.amountMax() != null) {
                p.add(cb.lessThanOrEqualTo(cb.abs(root.get("amount")), f.amountMax()));
            }
            if (f.status() != null) {
                p.add(cb.equal(root.get("status"), f.status()));
            }
            if (f.q() != null) {
                String digits = f.q().replaceAll("[.,\\s đ]", "").replace("vnd", "");
                Predicate text = cb.like(root.get("searchText"), "%" + Text.fold(f.q()).replace("%", "").replace("_", "") + "%");
                if (digits.matches("\\d{1,15}")) {
                    // Nhập số thì khớp tuyệt đối giá trị số tiền
                    p.add(cb.or(text, cb.equal(cb.abs(root.get("amount")), Long.parseLong(digits))));
                } else {
                    p.add(text);
                }
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
    }

    private static final Sort NEWEST = Sort.by(Sort.Order.desc("date"), Sort.Order.desc("datetime"), Sort.Order.desc("createdAt"));

    // ---------- TX-01 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> list(String userId, Filter f, Integer page, Integer pageSize) {
        List<Txn> all = txns.findAll(spec(userId, f), NEWEST);
        PageMeta.Req req = PageMeta.req(page, pageSize, 10);
        List<Txn> slice = req.slice(all);
        Map<String, Account> accountMap = accountMap(userId);
        Map<LocalDate, Long> dayTotals = all.stream().filter(t -> !t.isTransfer())
                .collect(Collectors.groupingBy(Txn::getDate, Collectors.summingLong(Txn::getAmount)));
        Map<LocalDate, List<Map<String, Object>>> grouped = new LinkedHashMap<>();
        for (Txn t : slice) {
            grouped.computeIfAbsent(t.getDate(), d -> new ArrayList<>()).add(item(t, accountMap));
        }
        List<Map<String, Object>> data = new ArrayList<>();
        grouped.forEach((d, items) -> {
            Map<String, Object> g = new LinkedHashMap<>();
            g.put("date", d.toString());
            g.put("dayTotal", dayTotals.getOrDefault(d, 0L));
            g.put("items", items);
            data.add(g);
        });
        Map<String, Object> meta = PageMeta.meta(req, all.size());
        long income = all.stream().filter(t -> !t.isTransfer() && t.getAmount() > 0).mapToLong(Txn::getAmount).sum();
        long expense = all.stream().filter(t -> !t.isTransfer() && t.getAmount() < 0).mapToLong(Txn::getAmount).sum();
        meta.put("totals", Map.of("income", income, "expense", expense));
        return Map.of("data", data, "meta", meta);
    }

    Map<String, Account> accountMap(String userId) {
        return accounts.findByUserIdOrderByCreatedAt(userId).stream().collect(Collectors.toMap(Account::getId, Function.identity()));
    }

    Map<String, Object> item(Txn t, Map<String, Account> accountMap) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("accountId", t.getAccountId());
        Account a = accountMap.get(t.getAccountId());
        m.put("accountLabel", a == null ? null : a.label());
        m.put("merchantName", t.getMerchantName());
        m.put("amount", t.getAmount());
        m.put("date", t.getDate().toString());
        m.put("status", t.getStatus());
        m.put("category", categoryRef(t));
        m.put("isRecurring", t.isRecurring());
        return m;
    }

    Map<String, Object> categoryRef(Txn t) {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("id", t.getCategoryId());
        c.put("name", categories.name(t.getCategoryId()));
        c.put("source", t.getCategorySource());
        return c;
    }

    public Map<String, Object> full(Txn t, Map<String, Account> accountMap) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("accountId", t.getAccountId());
        Account a = accountMap.get(t.getAccountId());
        m.put("accountLabel", a == null ? null : a.label());
        m.put("merchantName", t.getMerchantName());
        m.put("description", t.getDescription());
        m.put("amount", t.getAmount());
        m.put("currency", "VND");
        m.put("date", t.getDate().toString());
        m.put("datetime", t.getDatetime());
        m.put("status", t.getStatus());
        m.put("category", categoryRef(t));
        m.put("note", t.getNote());
        m.put("isRecurring", t.isRecurring());
        m.put("isTransfer", t.isTransfer());
        m.put("externalId", t.getExternalId());
        return m;
    }

    // ---------- TX-02 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> get(String userId, String id) {
        Txn t = txns.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
        return full(t, accountMap(userId));
    }

    // ---------- TX-03 ----------
    @Transactional
    public Map<String, Object> update(String userId, String id, Map<String, Object> body) {
        Txn t = txns.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
        Checks c = new Checks();
        String categoryId = body.containsKey("categoryId") && body.get("categoryId") != null ? body.get("categoryId").toString() : null;
        if (categoryId != null && categories.find(categoryId).isEmpty()) {
            c.invalid("categoryId", "Danh mục không tồn tại", "Unknown category");
        }
        String note = null;
        boolean noteSet = body.containsKey("note");
        if (noteSet && body.get("note") != null) {
            note = body.get("note").toString();
            c.maxLength("note", note, 500);
        }
        c.throwIfAny();
        boolean applyToMerchant = Boolean.TRUE.equals(body.get("applyToMerchant"));
        int affected = 0;
        if (noteSet) {
            t.setNote(note == null || note.isBlank() ? null : note.trim());
        }
        if (categoryId != null) {
            if (applyToMerchant) {
                categories.saveMerchantRule(userId, t.getMerchantKey(), categoryId);
                for (Txn other : txns.findByUserIdAndMerchantKey(userId, t.getMerchantKey())) {
                    if (!categoryId.equals(other.getCategoryId()) || !"user".equals(other.getCategorySource())) {
                        affected++;
                    }
                    setCategory(other, categoryId);
                }
            } else {
                if (!categoryId.equals(t.getCategoryId()) || !"user".equals(t.getCategorySource())) {
                    affected = 1;
                }
                setCategory(t, categoryId);
            }
        } else if (noteSet) {
            affected = 1;
        }
        t.setSearchText(SyncService.searchText(t));
        t.setUpdatedAt(clock.instant());
        dashboardCache.evict(userId);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("transaction", full(t, accountMap(userId)));
        out.put("affectedTransactions", affected);
        return out;
    }

    private void setCategory(Txn t, String categoryId) {
        t.setCategoryId(categoryId);
        t.setCategorySource("user");
        t.setTransfer(Category.TRANSFER.equals(categoryId));
        t.setUpdatedAt(clock.instant());
    }

    // ---------- TX-04 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> summaryByCategory(String userId, Filter filter, String period) {
        if (period != null && !period.isBlank() && !List.of("month", "all").contains(period)) {
            Checks c = new Checks();
            c.outOfRange("period", "period phải là month hoặc all", "period must be month or all");
            c.throwIfAny();
        }
        boolean allTime = "all".equals(period);
        boolean income = "income".equals(filter.type());
        LocalDate from = filter.dateFrom();
        LocalDate to = filter.dateTo();
        if (!allTime && from == null && to == null) {
            // Mặc định: tháng hiện tại (storyboard C03)
            YearMonth month = Times.thisMonth(clock);
            from = month.atDay(1);
            to = month.atEndOfMonth();
        }
        // Cùng quy tắc với TX-01 scope=spending: đã ghi sổ, bỏ chuyển khoản, chỉ tài khoản chi tiêu.
        // type=income → cơ cấu thu nhập; all/expense → cơ cấu chi tiêu.
        Filter f = new Filter(filter.q(), filter.accountIds(), filter.categoryIds(), income ? "income" : "expense", from, to,
                filter.amountMin(), filter.amountMax(), "posted", true);
        List<Txn> list = txns.findAll(spec(userId, f));
        Map<String, long[]> byCat = new LinkedHashMap<>();
        for (Txn t : list) {
            long[] v = byCat.computeIfAbsent(t.getCategoryId(), k -> new long[2]);
            v[0] += Math.abs(t.getAmount());
            v[1]++;
        }
        List<Map.Entry<String, long[]>> entries = byCat.entrySet().stream()
                .sorted((a, b) -> Long.compare(b.getValue()[0], a.getValue()[0])).toList();
        List<Double> shares = com.finwise.common.Money.shares(entries.stream().map(e -> e.getValue()[0]).toList());
        long total = entries.stream().mapToLong(e -> e.getValue()[0]).sum();
        List<Map<String, Object>> cats = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            var e = entries.get(i);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("category", categories.ref(e.getKey()));
            m.put("amount", e.getValue()[0]);
            m.put("percent", shares.get(i));
            m.put("transactionCount", e.getValue()[1]);
            cats.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("type", income ? "income" : "expense");
        out.put("dateFrom", from == null ? null : from.toString());
        out.put("dateTo", to == null ? null : to.toString());
        out.put("total", income ? total : -total);
        out.put("transactionCount", list.size());
        out.put("categories", cats);
        return out;
    }

    // ---------- TX-05 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> recurring(String userId) {
        List<RecurringStream> list = streams.findByUserIdOrderByNextExpectedDate(userId);
        List<Map<String, Object>> data = new ArrayList<>();
        long monthly = 0;
        for (RecurringStream s : list) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("merchantName", s.getMerchantName());
            m.put("category", categories.ref(s.getCategoryId()));
            m.put("frequency", s.getFrequency());
            m.put("averageAmount", s.getAverageAmount());
            m.put("monthlyAmount", RecurringService.monthly(s));
            m.put("lastDate", s.getLastDate() == null ? null : s.getLastDate().toString());
            m.put("nextExpectedDate", "active".equals(s.getStatus()) && s.getNextExpectedDate() != null ? s.getNextExpectedDate().toString() : null);
            m.put("status", s.getStatus());
            m.put("autoDetected", s.isAutoDetected());
            data.add(m);
            if ("active".equals(s.getStatus())) {
                monthly += RecurringService.monthly(s);
            }
        }
        data.sort((a, b) -> {
            boolean aa = "active".equals(a.get("status"));
            boolean bb = "active".equals(b.get("status"));
            return aa == bb ? 0 : aa ? -1 : 1;
        });
        return Map.of("data", data, "meta", Map.of("monthlyTotal", monthly));
    }

    // ---------- TX-06 ----------
    @Transactional(readOnly = true)
    public ResponseEntity<byte[]> export(String userId, Filter f) {
        long count = txns.count(spec(userId, f));
        if (count > EXPORT_LIMIT) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, Lang.t("Có " + count + " giao dịch, vượt giới hạn 50.000 dòng. Hãy thu hẹp bộ lọc",
                    "Too many rows (" + count + "), narrow the filter"),
                    List.of(Checks.detail("dateFrom", "OUT_OF_RANGE", Lang.t("Hãy thu hẹp khoảng thời gian", "Narrow the date range"))));
        }
        List<Txn> all = txns.findAll(spec(userId, f), NEWEST);
        Map<String, Account> accountMap = accountMap(userId);
        Csv csv = new Csv().row("Ngày", "Tài khoản", "Merchant", "Mô tả", "Số tiền", "Danh mục", "Trạng thái", "Ghi chú");
        for (Txn t : all) {
            Account a = accountMap.get(t.getAccountId());
            csv.row(t.getDate().toString(), a == null ? "" : a.label(), t.getMerchantName(), t.getDescription(), t.getAmount(),
                    categories.name(t.getCategoryId()), "posted".equals(t.getStatus()) ? "Đã ghi sổ" : "Đang xử lý", t.getNote());
        }
        return csv.response("finwise-transactions-" + Times.today(clock) + ".csv");
    }

    // ---------- TX-07 ----------
    public List<Map<String, Object>> categories() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Category c : categories.list()) {
            Map<String, Object> m = categories.view(c);
            m.put("kind", c.getKind());
            m.put("plaidPrimary", c.plaidPrimaryList());
            out.add(m);
        }
        return out;
    }
}
