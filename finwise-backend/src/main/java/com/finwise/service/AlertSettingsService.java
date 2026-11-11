package com.finwise.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finwise.common.ApiException;
import com.finwise.common.Checks;
import com.finwise.common.ErrorCode;
import com.finwise.entity.Account;
import com.finwise.entity.AlertSettingsRow;
import com.finwise.entity.Debt;
import com.finwise.entity.UserPreference;
import com.finwise.repo.AccountRepo;
import com.finwise.repo.AlertSettingsRepo;
import com.finwise.repo.DebtRepo;
import com.finwise.repo.UserPreferenceRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * AlertSettingsService (M6, F07). Cài đặt lưu dạng JSON; khối {@code channels} là CÙNG dữ liệu với
 * notifyInApp / notifyEmail của SET-01/02 (lưu ở user_preferences).
 */
@Service
public class AlertSettingsService {

    public static final Set<Integer> THRESHOLDS = Set.of(80, 90, 100);

    /** Cài đặt đã phân tích, dùng cho bộ đánh giá cảnh báo. */
    public record Settings(boolean budgetEnabled, int thresholdPercent, Map<String, Long> budgets,
                           boolean anomalyEnabled, long anomalyThreshold, boolean newMerchant, boolean unusualTime,
                           boolean reminderEnabled, int daysBefore, List<String> reminderDebtIds,
                           boolean lowBalanceEnabled, long lowBalanceThreshold, List<String> lowBalanceAccountIds,
                           boolean inApp, boolean email) {
    }

    private final AlertSettingsRepo repo;
    private final UserPreferenceRepo preferences;
    private final DebtRepo debts;
    private final AccountRepo accounts;
    private final CategoryService categories;
    private final ObjectMapper mapper;
    private final Clock clock;

    public AlertSettingsService(AlertSettingsRepo repo, UserPreferenceRepo preferences, DebtRepo debts, AccountRepo accounts,
                                CategoryService categories, ObjectMapper mapper, Clock clock) {
        this.repo = repo;
        this.preferences = preferences;
        this.debts = debts;
        this.accounts = accounts;
        this.categories = categories;
        this.mapper = mapper;
        this.clock = clock;
    }

    /** Mặc định (API_CONTRACT ALRT-01): ngân sách 90%, bất thường 5.000.000, nhắc nợ trước 3 ngày, số dư thấp 500.000. */
    Map<String, Object> defaults(String userId) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("budget", new LinkedHashMap<>(Map.of("enabled", true, "thresholdPercent", 90, "categories", new ArrayList<>())));
        Map<String, Object> anomaly = new LinkedHashMap<>();
        anomaly.put("enabled", true);
        anomaly.put("amountThreshold", 5_000_000L);
        anomaly.put("newMerchant", true);
        anomaly.put("unusualTime", false);
        s.put("anomaly", anomaly);
        Map<String, Object> reminder = new LinkedHashMap<>();
        reminder.put("enabled", true);
        reminder.put("daysBefore", 3);
        reminder.put("debtIds", debts.findByUserIdAndStatus(userId, "active").stream().map(Debt::getId).toList());
        s.put("reminder", reminder);
        Map<String, Object> low = new LinkedHashMap<>();
        low.put("enabled", true);
        low.put("threshold", 500_000L);
        low.put("accountIds", new ArrayList<>());
        s.put("lowBalance", low);
        return s;
    }

    @SuppressWarnings("unchecked")
    Map<String, Object> stored(String userId) {
        return repo.findById(userId).map(r -> {
            try {
                return (Map<String, Object>) mapper.readValue(r.getSettingsJson(), Map.class);
            } catch (Exception e) {
                return null;
            }
        }).orElse(null);
    }

    // ---------- ALRT-01 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> get(String userId) {
        Map<String, Object> s = stored(userId);
        boolean isDefault = s == null;
        if (s == null) {
            s = defaults(userId);
        }
        UserPreference p = preferences.findById(userId).orElseGet(UserPreference::new);
        s.put("channels", new LinkedHashMap<>(Map.of("inApp", p.isNotifyInApp(), "email", p.isNotifyEmail())));
        enrichNames(s);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("settings", s);
        out.put("isDefault", isDefault);
        List<Map<String, Object>> available = new ArrayList<>();
        for (Debt d : debts.findByUserIdAndStatus(userId, "active")) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", d.getId());
            m.put("name", d.getName());
            m.put("monthlyPayment", d.getMonthlyPayment());
            m.put("paymentDay", d.getPaymentDay());
            available.add(m);
        }
        out.put("availableDebts", available);
        out.put("availableAccounts", accounts.active(userId).stream().filter(a -> "depository".equals(a.getType()))
                .map(a -> Map.of("id", a.getId(), "label", a.label())).toList());
        return out;
    }

    @SuppressWarnings("unchecked")
    private void enrichNames(Map<String, Object> s) {
        Object budget = s.get("budget");
        if (budget instanceof Map<?, ?> b && b.get("categories") instanceof List<?> cats) {
            for (Object o : cats) {
                if (o instanceof Map<?, ?> m) {
                    ((Map<String, Object>) m).put("name", categories.name(String.valueOf(m.get("categoryId"))));
                }
            }
        }
    }

    // ---------- ALRT-02 ----------
    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> put(String userId, Map<String, Object> body) {
        Object inner = body.get("settings") instanceof Map<?, ?> m ? m : body;
        Map<String, Object> s = (Map<String, Object>) inner;
        Checks c = new Checks();
        Map<String, Object> clean = new LinkedHashMap<>();
        Set<String> userDebts = debts.findByUserIdOrderByCreatedAt(userId).stream().map(Debt::getId).collect(Collectors.toSet());
        Set<String> userAccounts = accounts.findByUserIdOrderByCreatedAt(userId).stream().map(Account::getId).collect(Collectors.toSet());

        Map<String, Object> budget = section(s, "budget", c);
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("enabled", bool(budget, "enabled", true));
        Object tp = budget.get("thresholdPercent");
        int threshold = tp instanceof Number n ? n.intValue() : 90;
        if (!THRESHOLDS.contains(threshold) || (tp != null && !(tp instanceof Number))) {
            c.outOfRange("budget.thresholdPercent", "Ngưỡng ngân sách phải là 80, 90 hoặc 100", "thresholdPercent must be 80, 90 or 100");
        }
        b.put("thresholdPercent", threshold);
        List<Map<String, Object>> cats = new ArrayList<>();
        if (budget.get("categories") instanceof List<?> list) {
            int i = 0;
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    String catId = String.valueOf(m.get("categoryId"));
                    Object lim = m.get("monthlyLimit");
                    if (categories.find(catId).filter(cat -> "expense".equals(cat.getKind())).isEmpty()) {
                        c.invalid("budget.categories[" + i + "].categoryId", "Danh mục không hợp lệ", "Invalid category");
                    } else if (!(lim instanceof Number n) || n.longValue() < 0) {
                        c.outOfRange("budget.categories[" + i + "].monthlyLimit", "Ngân sách phải là số ≥ 0", "monthlyLimit must be ≥ 0");
                    } else if (cats.stream().noneMatch(x -> x.get("categoryId").equals(catId))) {
                        cats.add(new LinkedHashMap<>(Map.of("categoryId", catId, "monthlyLimit", ((Number) lim).longValue())));
                    }
                }
                i++;
            }
        }
        b.put("categories", cats);
        clean.put("budget", b);

        Map<String, Object> anomaly = section(s, "anomaly", c);
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("enabled", bool(anomaly, "enabled", true));
        long amt = num(anomaly, "amountThreshold", 5_000_000L, c, "anomaly.amountThreshold");
        a.put("amountThreshold", amt);
        a.put("newMerchant", bool(anomaly, "newMerchant", true));
        a.put("unusualTime", bool(anomaly, "unusualTime", false));
        clean.put("anomaly", a);

        Map<String, Object> reminder = section(s, "reminder", c);
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("enabled", bool(reminder, "enabled", true));
        long days = num(reminder, "daysBefore", 3L, c, "reminder.daysBefore");
        if (days < 1 || days > 30) {
            c.outOfRange("reminder.daysBefore", "Số ngày nhắc trước phải từ 1 đến 30", "daysBefore must be 1–30");
        }
        r.put("daysBefore", (int) days);
        List<String> debtIds = ids(reminder.get("debtIds"));
        for (String id : debtIds) {
            if (!userDebts.contains(id)) {
                c.invalid("reminder.debtIds", "Khoản nợ không thuộc tài khoản của bạn", "Unknown debt id");
            }
        }
        r.put("debtIds", debtIds);
        clean.put("reminder", r);

        Map<String, Object> low = section(s, "lowBalance", c);
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("enabled", bool(low, "enabled", true));
        l.put("threshold", num(low, "threshold", 500_000L, c, "lowBalance.threshold"));
        List<String> accIds = ids(low.get("accountIds"));
        for (String id : accIds) {
            if (!userAccounts.contains(id)) {
                c.invalid("lowBalance.accountIds", "Tài khoản không thuộc người dùng", "Unknown account id");
            }
        }
        l.put("accountIds", accIds);
        clean.put("lowBalance", l);

        Map<String, Object> channels = s.get("channels") instanceof Map<?, ?> ch ? (Map<String, Object>) ch : Map.of();
        c.throwIfAny();

        try {
            AlertSettingsRow row = repo.findById(userId).orElseGet(AlertSettingsRow::new);
            row.setUserId(userId);
            row.setSettingsJson(mapper.writeValueAsString(clean));
            row.setUpdatedAt(clock.instant());
            repo.save(row);
        } catch (Exception e) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR);
        }
        if (!channels.isEmpty()) {
            UserPreference p = preferences.findById(userId).orElseGet(() -> {
                UserPreference np = new UserPreference();
                np.setUserId(userId);
                return np;
            });
            if (channels.get("inApp") instanceof Boolean v) {
                p.setNotifyInApp(v);
            }
            if (channels.get("email") instanceof Boolean v) {
                p.setNotifyEmail(v);
            }
            preferences.save(p);
        }
        Map<String, Object> current = get(userId);
        return Map.of("settings", current.get("settings"), "savedAt", clock.instant());
    }

    // ---------- ALRT-03 ----------
    @Transactional
    public Map<String, Object> reset(String userId) {
        repo.deleteById(userId);
        repo.flush();
        UserPreference p = preferences.findById(userId).orElse(null);
        if (p != null) {
            p.setNotifyInApp(true);
            p.setNotifyEmail(false);
        }
        Map<String, Object> out = get(userId);
        // Lưu bộ mặc định làm cài đặt hiện tại
        try {
            Map<String, Object> s = new LinkedHashMap<>(defaults(userId));
            AlertSettingsRow row = new AlertSettingsRow();
            row.setUserId(userId);
            row.setSettingsJson(mapper.writeValueAsString(s));
            row.setUpdatedAt(clock.instant());
            repo.save(row);
        } catch (Exception e) {
            throw new ApiException(ErrorCode.INTERNAL_ERROR);
        }
        out.put("isDefault", true);
        return out;
    }

    /** Cài đặt đã phân tích cho bộ đánh giá cảnh báo. */
    @Transactional(readOnly = true)
    @SuppressWarnings("unchecked")
    public Settings settings(String userId) {
        Map<String, Object> s = stored(userId);
        if (s == null) {
            s = defaults(userId);
        }
        Map<String, Object> b = (Map<String, Object>) s.getOrDefault("budget", Map.of());
        Map<String, Long> budgets = new LinkedHashMap<>();
        if (b.get("categories") instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m && m.get("monthlyLimit") instanceof Number n) {
                    budgets.put(String.valueOf(m.get("categoryId")), n.longValue());
                }
            }
        }
        Map<String, Object> a = (Map<String, Object>) s.getOrDefault("anomaly", Map.of());
        Map<String, Object> r = (Map<String, Object>) s.getOrDefault("reminder", Map.of());
        Map<String, Object> l = (Map<String, Object>) s.getOrDefault("lowBalance", Map.of());
        UserPreference p = preferences.findById(userId).orElseGet(UserPreference::new);
        return new Settings(bool(b, "enabled", true), intOf(b.get("thresholdPercent"), 90), budgets,
                bool(a, "enabled", true), longOf(a.get("amountThreshold"), 5_000_000L), bool(a, "newMerchant", true), bool(a, "unusualTime", false),
                bool(r, "enabled", true), intOf(r.get("daysBefore"), 3), ids(r.get("debtIds")),
                bool(l, "enabled", true), longOf(l.get("threshold"), 500_000L), ids(l.get("accountIds")),
                p.isNotifyInApp(), p.isNotifyEmail());
    }

    /** Ghi ngân sách cho dữ liệu mẫu. */
    @Transactional
    public void saveRaw(String userId, Map<String, Object> settings) {
        try {
            AlertSettingsRow row = repo.findById(userId).orElseGet(AlertSettingsRow::new);
            row.setUserId(userId);
            row.setSettingsJson(mapper.writeValueAsString(settings));
            row.setUpdatedAt(clock.instant());
            repo.save(row);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public Map<String, Object> defaultsFor(String userId) {
        return defaults(userId);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> section(Map<String, Object> s, String key, Checks c) {
        Object v = s.get(key);
        if (v == null) {
            c.required(key, null);
            return Map.of();
        }
        if (!(v instanceof Map<?, ?>)) {
            c.invalid(key, key + " phải là object", key + " must be an object");
            return Map.of();
        }
        return (Map<String, Object>) v;
    }

    private static boolean bool(Map<String, Object> m, String key, boolean def) {
        return m.get(key) instanceof Boolean b ? b : def;
    }

    private static long num(Map<String, Object> m, String key, long def, Checks c, String field) {
        Object v = m.get(key);
        if (v == null) {
            return def;
        }
        if (!(v instanceof Number n) || n.longValue() < 0) {
            c.outOfRange(field, field + " phải là số ≥ 0", field + " must be ≥ 0");
            return def;
        }
        return n.longValue();
    }

    private static int intOf(Object v, int def) {
        return v instanceof Number n ? n.intValue() : def;
    }

    private static long longOf(Object v, long def) {
        return v instanceof Number n ? n.longValue() : def;
    }

    private static List<String> ids(Object v) {
        List<String> out = new ArrayList<>();
        if (v instanceof List<?> list) {
            for (Object o : list) {
                if (o != null && !out.contains(o.toString())) {
                    out.add(o.toString());
                }
            }
        }
        return out;
    }
}
