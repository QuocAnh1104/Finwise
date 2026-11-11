package com.finwise.service;

import com.finwise.entity.Category;
import com.finwise.repo.CategoryRepo;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * CategoryMapper (M3): ánh xạ personal_finance_category của Plaid sang danh mục ứng dụng, kèm quy tắc theo merchant
 * do người dùng đặt. Mọi giao dịch có đúng một danh mục (mặc định "Khác").
 */
@Service
public class CategoryService {

    private final CategoryRepo repo;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private volatile Map<String, Category> byId;

    public CategoryService(CategoryRepo repo, JdbcTemplate jdbc, Clock clock) {
        this.repo = repo;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public Map<String, Category> all() {
        Map<String, Category> m = byId;
        if (m == null) {
            m = new LinkedHashMap<>();
            for (Category c : repo.findAllByOrderBySortOrder()) {
                m.put(c.getId(), c);
            }
            byId = m;
        }
        return m;
    }

    public List<Category> list() {
        return List.copyOf(all().values());
    }

    public Optional<Category> find(String id) {
        return Optional.ofNullable(id == null ? null : all().get(id));
    }

    public String name(String id) {
        return find(id).map(Category::getName).orElse("Khác");
    }

    public boolean isTransfer(String categoryId) {
        return Category.TRANSFER.equals(categoryId);
    }

    /** Từ khóa merchant khi Plaid chỉ trả OTHER / không có danh mục (thường gặp ở dữ liệu thật). */
    private static final String[][] KEYWORDS = {
            {"cat_shop", "amazon", "walmart", "target", "costco", "ebay", "best buy", "ikea", "shopee", "lazada", "tiki", "uniqlo", "apple store"},
            {"cat_food", "eleven", "starbucks", "mcdonald", "kfc", "burger", "pizza", "coffee", "cafe", "restaurant", "doordash", "grubhub",
                    "uber eats", "chipotle", "subway", "grab food", "shopeefood", "pho", "com tam", "circle k", "bach hoa"},
            {"cat_move", "uber", "lyft", "grab", "shell", "chevron", "exxon", "parking", "petrolimex", "airline", "airways"},
            {"cat_ent", "netflix", "spotify", "apple.com/bill", "itunes", "steam", "playstation", "xbox", "hulu", "disney", "youtube", "cgv"},
            {"cat_bills", "at&t", "verizon", "t-mobile", "comcast", "electric", "water", "viettel", "evn", "fee", "openai"},
            {"cat_health", "pharmacy", "cvs", "walgreens", "clinic", "hospital", "pharmacity"},
    };

    static String byKeyword(String merchant) {
        String m = com.finwise.common.Text.fold(merchant);
        if (m.isEmpty()) {
            return null;
        }
        for (String[] group : KEYWORDS) {
            for (int i = 1; i < group.length; i++) {
                if (m.contains(group[i])) {
                    return group[0];
                }
            }
        }
        return null;
    }

    /** Có tên merchant: dùng thêm từ khóa khi Plaid chỉ trả OTHER / GENERAL_SERVICES. */
    public String map(String pfcPrimary, String pfcDetailed, long amount, String merchant) {
        String mapped = map(pfcPrimary, pfcDetailed, amount);
        if (amount < 0 && Category.OTHER.equals(mapped)) {
            String k = byKeyword(merchant);
            if (k != null) {
                return k;
            }
        }
        return mapped;
    }

    /** Danh mục theo dữ liệu Plaid; {@code amount} theo quy ước ứng dụng (âm = chi). */
    public String map(String pfcPrimary, String pfcDetailed, long amount) {
        String primary = pfcPrimary == null ? "" : pfcPrimary;
        if (primary.startsWith("TRANSFER")) {
            return Category.TRANSFER;
        }
        if (primary.equals("INCOME")) {
            return "INCOME_WAGES".equals(pfcDetailed) ? Category.SALARY : Category.OTHER_INCOME;
        }
        if (amount > 0) {
            return Category.OTHER_INCOME;
        }
        if ("GENERAL_SERVICES_EDUCATION".equals(pfcDetailed)) {
            return "cat_edu";
        }
        if (pfcDetailed != null && pfcDetailed.startsWith("GENERAL_SERVICES_INSURANCE")) {
            return "cat_bills";
        }
        for (Category c : all().values()) {
            if ("expense".equals(c.getKind()) && c.plaidPrimaryList().contains(primary)) {
                return c.getId();
            }
        }
        return Category.OTHER;
    }

    public Optional<String> merchantRule(String userId, String merchantKey) {
        List<String> r = jdbc.queryForList("select category_id from merchant_category_rules where user_id = ? and merchant_key = ?",
                String.class, userId, merchantKey);
        return r.stream().findFirst();
    }

    public void saveMerchantRule(String userId, String merchantKey, String categoryId) {
        jdbc.update("delete from merchant_category_rules where user_id = ? and merchant_key = ?", userId, merchantKey);
        jdbc.update("insert into merchant_category_rules (user_id, merchant_key, category_id, created_at) values (?, ?, ?, ?)",
                userId, merchantKey, categoryId, Timestamp.from(clock.instant()));
    }

    public Map<String, Object> view(Category c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("key", c.getKey());
        m.put("name", c.getName());
        m.put("icon", c.getIcon());
        m.put("color", c.getColor());
        return m;
    }

    public Map<String, Object> ref(String categoryId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", categoryId);
        m.put("name", name(categoryId));
        return m;
    }
}
