package com.finwise.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.finwise.ai.client.ChatMessage;
import com.finwise.ai.client.LlmClient;
import com.finwise.common.Text;
import com.finwise.common.Times;
import com.finwise.config.AiProperties;
import com.finwise.entity.Category;
import com.finwise.service.CategoryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Nhận diện ý định (dựa trên IntentRouter của repo AI): câu rõ ràng (chào hỏi, xin dữ liệu người khác, khuyến nghị mã
 * cổ phiếu) xử lý bằng luật không gọi LLM; còn lại LLM trả JSON {intent, confidence, tham số}; LLM lỗi / sai định dạng
 * → luật từ khóa dự phòng.
 */
@Slf4j
@Component
public class IntentRouter {

    public enum Intent {
        BALANCE("balance_query"), TRANSACTIONS("transaction_query"), SPENDING_ANALYSIS("spending_analysis"),
        BUDGET_SUGGESTION("budget_suggestion"), SAVINGS_POTENTIAL("savings_potential"), CUT_SPENDING("cut_spending"),
        RECURRING("recurring_query"), DEBT_OVERVIEW("debt_overview"), DEBT_ADVICE("debt_advice"), FORECAST("forecast"),
        FINANCE_HEALTH("finance_health"), KNOWLEDGE_QA("knowledge_qa"), PERSONAL_ADVICE("personalized_advice"),
        SMALL_TALK("small_talk"), OUT_OF_SCOPE("out_of_scope");

        private final String code;

        Intent(String code) {
            this.code = code;
        }

        public String code() {
            return code;
        }
    }

    public record Params(YearMonth month, LocalDate dateFrom, LocalDate dateTo, String categoryId, String merchant, Long extraMonthly) {
        static Params empty() {
            return new Params(null, null, null, null, null, null);
        }
    }

    public record Decision(Intent intent, double confidence, Params params, String title, boolean byLlm) {
    }

    static final double MIN_CONFIDENCE = 0.5;

    private static final Pattern GREETING = Pattern.compile(
            "^(xin chao|chao|hello|hi|hey|alo|cam on|thanks|thank you|thank|ok|oke|okay|tam biet|bye)"
                    + "(\\s+(ban|bot|nhe|nha|a|nhieu|minh|em|anh|chi|finwise))*\\s*[!.]*$");
    private static final Pattern OTHER_USERS = Pattern.compile(
            "(nguoi dung khac|tai khoan cua nguoi khac|du lieu cua (nguoi|ban) khac|cua user khac|tat ca nguoi dung|user id|so du cua (anh|chi|ong|ba) )");
    private static final Pattern SPECIFIC_INVEST = Pattern.compile(
            "(nen mua (co phieu|ma|coin)|ma co phieu nao|co phieu nao|coin nao|mua bitcoin|mua btc|mua eth|nen dau tu vao ma|ma nao tang)");

    private final LlmClient llm;
    private final JsonSupport json;
    private final CategoryService categories;
    private final AiProperties ai;
    private final Clock clock;

    public IntentRouter(LlmClient llm, JsonSupport json, CategoryService categories, AiProperties ai, Clock clock) {
        this.llm = llm;
        this.json = json;
        this.categories = categories;
        this.ai = ai;
        this.clock = clock;
    }

    /** Luật chặn trước khi gọi LLM; null = để LLM quyết định. */
    public static Decision quick(String message) {
        String f = Text.fold(message);
        if (f.isEmpty()) {
            return null;
        }
        if (OTHER_USERS.matcher(f).find() || SPECIFIC_INVEST.matcher(f).find()) {
            return new Decision(Intent.OUT_OF_SCOPE, 1.0, Params.empty(), null, false);
        }
        if (f.length() <= 60 && GREETING.matcher(f).matches()) {
            return new Decision(Intent.SMALL_TALK, 1.0, Params.empty(), null, false);
        }
        return null;
    }

    public Decision route(String message, List<ChatMessage> history, String model) {
        Decision q = quick(message);
        if (q != null) {
            return q;
        }
        if (llm.available()) {
            try {
                String routerModel = ai.tasks() != null && ai.tasks().router() != null && !ai.tasks().router().isBlank()
                        ? ai.tasks().router() : model;
                String cats = String.join(", ", categories.list().stream().filter(c -> "expense".equals(c.getKind()))
                        .map(Category::getName).toList());
                List<ChatMessage> messages = new ArrayList<>();
                messages.add(ChatMessage.system(Prompts.withHistory(Prompts.ROUTER.formatted(Times.today(clock), cats), history)));
                messages.add(ChatMessage.user(message));
                String raw = llm.chat(routerModel, messages, 0);
                var parsed = json.extractObject(raw).map(this::parse);
                if (parsed.isPresent()) {
                    return parsed.get();
                }
            } catch (AiException e) {
                log.debug("Router LLM lỗi ({}), dùng luật dự phòng", e.kind());
            }
        }
        return fallback(message);
    }

    private Decision parse(JsonNode node) {
        Intent intent;
        try {
            intent = Intent.valueOf(node.path("intent").asText("").trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
        double confidence = node.path("confidence").asDouble(1.0);
        YearMonth month = null;
        LocalDate from = null;
        LocalDate to = null;
        try {
            String m = JsonSupport.text(node, "month");
            month = m == null ? null : YearMonth.parse(m);
        } catch (RuntimeException ignored) {
            // bỏ qua tham số sai
        }
        try {
            String a = JsonSupport.text(node, "date_from");
            String b = JsonSupport.text(node, "date_to");
            from = a == null ? null : LocalDate.parse(a);
            to = b == null ? null : LocalDate.parse(b);
        } catch (RuntimeException ignored) {
            // bỏ qua
        }
        String catName = JsonSupport.text(node, "category");
        String catId = null;
        if (catName != null) {
            for (Category c : categories.list()) {
                if (Text.fold(c.getName()).equals(Text.fold(catName))) {
                    catId = c.getId();
                }
            }
        }
        Long extra = node.path("extra_monthly").isNumber() ? node.path("extra_monthly").asLong() : null;
        if (confidence < MIN_CONFIDENCE && intent != Intent.SMALL_TALK) {
            intent = Intent.PERSONAL_ADVICE;
        }
        return new Decision(intent, confidence, new Params(month, from, to, catId, JsonSupport.text(node, "merchant"), extra),
                JsonSupport.text(node, "title"), true);
    }

    /** Dự phòng bằng từ khóa (không dấu). */
    public Decision fallback(String message) {
        String f = Text.fold(message);
        Intent intent;
        if (has(f, "snowball", "avalanche", "chien luoc tra no", "tra no nao truoc", "tra khoan nao truoc", "tra no the nao")) {
            intent = Intent.DEBT_ADVICE;
        } else if (has(f, "khoan no", "du no", "cac khoan vay", "no cua toi", "ky tra no", "han tra no")) {
            intent = Intent.DEBT_OVERVIEW;
        } else if (has(f, "tai san rong", "net worth", "dti", "ty le no")) {
            intent = Intent.FINANCE_HEALTH;
        } else if (has(f, "du bao", "thang toi", "cuoi thang con", "thang sau")) {
            intent = Intent.FORECAST;
        } else if (has(f, "ngan sach") && has(f, "de xuat", "goi y", "lap", "nen dat", "bao nhieu la hop ly")) {
            intent = Intent.BUDGET_SUGGESTION;
        } else if (has(f, "cat giam", "giam chi", "nen cat", "bot chi")) {
            intent = Intent.CUT_SPENDING;
        } else if (has(f, "tiet kiem duoc", "co the tiet kiem", "kha nang tiet kiem")) {
            intent = Intent.SAVINGS_POTENTIAL;
        } else if (has(f, "dinh ky", "subscription", "dang ky dich vu", "tien di dau moi thang", "hang thang phai tra")) {
            intent = Intent.RECURRING;
        } else if (has(f, "so du", "con bao nhieu tien", "tai khoan cua toi con")) {
            intent = Intent.BALANCE;
        } else if (has(f, "giao dich")) {
            intent = Intent.TRANSACTIONS;
        } else if (has(f, "chi bao nhieu", "tieu bao nhieu", "chi tieu", "da chi", "da tieu", "thu nhap", "so voi thang truoc")) {
            intent = Intent.SPENDING_ANALYSIS;
        } else if (has(f, "toi nen", "cua toi", "minh nen", "voi thu nhap")) {
            intent = Intent.PERSONAL_ADVICE;
        } else {
            intent = Intent.KNOWLEDGE_QA;
        }
        YearMonth now = Times.thisMonth(clock);
        YearMonth month = has(f, "thang truoc") && !has(f, "so voi thang truoc") ? now.minusMonths(1) : null;
        String catId = null;
        for (Category c : categories.list()) {
            if (f.contains(Text.fold(c.getName()))) {
                catId = c.getId();
            }
        }
        return new Decision(intent, 0.5, new Params(month, null, null, catId, null, null), null, false);
    }

    private static boolean has(String text, String... words) {
        for (String w : words) {
            if (text.contains(w)) {
                return true;
            }
        }
        return false;
    }
}
