package com.finwise.ai;

import com.finwise.ai.IntentRouter.Intent;
import com.finwise.ai.client.ChatMessage;
import com.finwise.ai.client.LlmClient;
import com.finwise.ai.rag.QueryEmbeddings;
import com.finwise.ai.rag.Retriever;
import com.finwise.common.Text;
import com.finwise.common.Times;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ChatOrchestrator (M7): nhận diện ý định → gọi công cụ dữ liệu (chỉ dữ liệu của người đang đăng nhập) → truy xuất RAG
 * khi cần kiến thức → sinh câu trả lời tiếng Việt kèm nguồn, đẩy dần qua {@link Sink} (SSE).
 * F17–F21, F23 đều đi qua đây; khác nhau ở ý định (trả về trong {@code intent}).
 */
@Slf4j
@Component
public class ChatOrchestrator {

    public static final String NO_SOURCE_MESSAGE = "Mình chưa tìm thấy thông tin này trong nguồn tham khảo của hệ thống. "
            + "Bạn thử hỏi cụ thể hơn, hoặc hỏi về số liệu tài chính của chính bạn nhé.";
    static final String SMALL_TALK_REPLY = """
            Chào bạn! Mình là **Finwise AI**, trợ lý tài chính cá nhân của bạn. Bạn có thể hỏi mình:
            - Số dư và giao dịch: "Tài khoản của tôi còn bao nhiêu tiền?"
            - Phân tích chi tiêu: "Tháng này tôi chi bao nhiêu cho ăn uống?"
            - Ngân sách, tiết kiệm, cắt giảm: "Đề xuất ngân sách cho tôi", "Tôi có thể tiết kiệm bao nhiêu?"
            - Nợ: "Nên trả nợ theo Snowball hay Avalanche?"
            - Kiến thức tài chính: "Quy tắc 50/30/20 là gì?\"""";
    static final String OUT_OF_SCOPE_REPLY = "Xin lỗi, mình chỉ hỗ trợ các chủ đề tài chính cá nhân dựa trên dữ liệu của chính bạn. "
            + "Mình không cung cấp dữ liệu của người dùng khác và không đưa ra khuyến nghị mua / bán mã cổ phiếu, tiền mã hóa hay sản phẩm cụ thể. "
            + "Bạn có thể hỏi mình kiến thức chung, ví dụ cách đa dạng hóa hay quản lý rủi ro khi đầu tư.";

    private static final Set<Intent> NEEDS_RAG = Set.of(Intent.KNOWLEDGE_QA, Intent.PERSONAL_ADVICE, Intent.BUDGET_SUGGESTION,
            Intent.SAVINGS_POTENTIAL, Intent.CUT_SPENDING, Intent.DEBT_ADVICE);
    private static final Pattern CITATION = Pattern.compile("\\[(\\d{1,2})]");
    private static final int SHORT_FOLLOW_UP = 60;

    /** Nơi nhận tiến trình: trạng thái và từng đoạn chữ. */
    public interface Sink {
        void status(String phase);

        void token(String delta);

        boolean streaming();

        Sink NONE = new Sink() {
            @Override
            public void status(String phase) {
            }

            @Override
            public void token(String delta) {
            }

            @Override
            public boolean streaming() {
                return false;
            }
        };
    }

    public record Answer(String content, String intent, List<Map<String, Object>> sources, String retrievalJson, String title) {
    }

    private final IntentRouter router;
    private final ChatTools tools;
    private final Retriever retriever;
    private final QueryEmbeddings queryEmbeddings;
    private final LlmClient llm;
    private final ChatbotConfigService config;
    private final JsonSupport json;
    private final Clock clock;

    public ChatOrchestrator(IntentRouter router, ChatTools tools, Retriever retriever, QueryEmbeddings queryEmbeddings, LlmClient llm,
                            ChatbotConfigService config, JsonSupport json, Clock clock) {
        this.router = router;
        this.tools = tools;
        this.retriever = retriever;
        this.queryEmbeddings = queryEmbeddings;
        this.llm = llm;
        this.config = config;
        this.json = json;
        this.clock = clock;
    }

    /**
     * @param context ngữ cảnh hội thoại (CHAT-02), có thể null
     * @param userName tên hiển thị để xưng hô
     */
    public Answer answer(String userId, String userName, String question, List<ChatMessage> history, Map<String, Object> context, Sink sink) {
        ChatbotConfigService.Config cfg = config.current();
        sink.status("retrieving");
        IntentRouter.Decision quick = IntentRouter.quick(question);
        if (quick != null) {
            return staticReply(quick, sink);
        }
        if (!llm.available()) {
            throw new AiException(AiException.Kind.NOT_CONFIGURED);
        }
        String retrievalQuery = retrievalQuery(question, history);
        if (retriever.available()) {
            // Tính embedding song song với bước phân loại ý định (cách làm của repo AI)
            queryEmbeddings.prefetch(retrievalQuery);
        }
        IntentRouter.Decision d = router.route(question, history, cfg.llmModel());
        Intent intent = adjust(d.intent(), context);
        if (intent == Intent.SMALL_TALK || intent == Intent.OUT_OF_SCOPE) {
            return staticReply(new IntentRouter.Decision(intent, d.confidence(), d.params(), d.title(), d.byLlm()), sink);
        }

        List<ChatTools.ToolResult> results = runTools(userId, intent, d.params());
        Retriever.Result retrieval = null;
        if (NEEDS_RAG.contains(intent) && retriever.available()) {
            try {
                retrieval = retriever.retrieve(retrievalQuery, cfg.retrievalTopK(), cfg.topN(), cfg.confidenceThreshold());
            } catch (AiException e) {
                log.debug("Không truy xuất được RAG: {}", e.kind());
            }
        }
        if (intent == Intent.KNOWLEDGE_QA && (retrieval == null || !retrieval.sufficient())) {
            // Không đủ nguồn: không gọi LLM, không bịa (F20)
            sink.token(NO_SOURCE_MESSAGE);
            return new Answer(NO_SOURCE_MESSAGE, intent.code(), List.of(), retrieval == null ? null : retrievalJson(retrieval), d.title());
        }
        List<Retriever.RetrievedChunk> chunks = retrieval == null ? List.of() : retrieval.chunks();

        Map<String, Object> userContext = new LinkedHashMap<>();
        userContext.put("today", Times.vnDate(Times.today(clock)));
        userContext.put("userName", userName);
        userContext.put("detectedIntent", intent.code());
        if (context != null && !context.isEmpty()) {
            userContext.put("conversationContext", context);
        }
        Map<String, Object> toolData = new LinkedHashMap<>();
        for (ChatTools.ToolResult r : results) {
            toolData.put(r.tool(), r.data());
        }
        userContext.put("data", toolData.isEmpty() ? "(không cần số liệu cá nhân cho câu hỏi này)" : toolData);

        String system = cfg.promptTemplate()
                .replace("{{user_context}}", json.pretty(userContext))
                .replace("{{retrieved_chunks}}", contextBlock(chunks));
        List<ChatMessage> messages = new ArrayList<>();
        messages.add(ChatMessage.system(system));
        messages.addAll(history);
        messages.add(ChatMessage.user(question));
        sink.status("generating");
        String text = sink.streaming()
                ? llm.stream(cfg.llmModel(), messages, ChatbotConfigService.TEMPERATURE, sink::token)
                : llm.chat(cfg.llmModel(), messages, ChatbotConfigService.TEMPERATURE);

        List<Map<String, Object>> sources = new ArrayList<>();
        for (ChatTools.ToolResult r : results) {
            if (r.source() != null) {
                sources.add(r.source());
            }
        }
        boolean refused = text.contains("chưa tìm thấy thông tin này trong nguồn");
        if (!refused) {
            sources.addAll(citations(text, chunks));
        }
        return new Answer(text.trim(), intent.code(), sources, retrieval == null ? null : retrievalJson(retrieval), d.title());
    }

    private Answer staticReply(IntentRouter.Decision d, Sink sink) {
        String text = d.intent() == Intent.SMALL_TALK ? SMALL_TALK_REPLY : OUT_OF_SCOPE_REPLY;
        sink.token(text);
        return new Answer(text, d.intent().code(), List.of(), null, null);
    }

    /** Ngữ cảnh mở hội thoại định hướng ý định khi câu hỏi chung chung. */
    private static Intent adjust(Intent intent, Map<String, Object> context) {
        if (context == null) {
            return intent;
        }
        Object type = context.get("type");
        if ("debt_strategy".equals(type) && (intent == Intent.KNOWLEDGE_QA || intent == Intent.PERSONAL_ADVICE)) {
            return Intent.DEBT_ADVICE;
        }
        if (("spending".equals(type) || "dashboard".equals(type)) && intent == Intent.PERSONAL_ADVICE) {
            return Intent.SPENDING_ANALYSIS;
        }
        return intent;
    }

    /** Tối đa 5 công cụ cho một câu hỏi. */
    List<ChatTools.ToolResult> runTools(String userId, Intent intent, IntentRouter.Params p) {
        List<ChatTools.ToolResult> out = new ArrayList<>();
        switch (intent) {
            case BALANCE -> out.add(tools.run(userId, "get_balances", () -> tools.balances(userId)));
            case TRANSACTIONS -> out.add(tools.run(userId, "get_transactions", () -> tools.transactions(userId, p)));
            case SPENDING_ANALYSIS -> out.add(tools.run(userId, "spending_summary", () -> tools.spending(userId, p)));
            case BUDGET_SUGGESTION -> {
                out.add(tools.run(userId, "budget_suggestion", () -> tools.budgetSuggestion(userId, p)));
                out.add(tools.run(userId, "recurring_list", () -> tools.recurring(userId)));
            }
            case SAVINGS_POTENTIAL -> out.add(tools.run(userId, "savings_potential", () -> tools.savings(userId)));
            case CUT_SPENDING -> {
                out.add(tools.run(userId, "cut_spending", () -> tools.cutSpending(userId)));
                out.add(tools.run(userId, "recurring_list", () -> tools.recurring(userId)));
            }
            case RECURRING -> out.add(tools.run(userId, "recurring_list", () -> tools.recurring(userId)));
            case DEBT_OVERVIEW -> out.add(tools.run(userId, "debts_overview", () -> tools.debtsOverview(userId)));
            case DEBT_ADVICE -> {
                out.add(tools.run(userId, "debts_overview", () -> tools.debtsOverview(userId)));
                out.add(tools.run(userId, "debt_strategy", () -> tools.debtStrategy(userId, p.extraMonthly())));
            }
            case FORECAST -> out.add(tools.run(userId, "forecast", () -> tools.forecast(userId)));
            case FINANCE_HEALTH -> out.add(tools.run(userId, "finance_health", () -> tools.financeHealth(userId)));
            case PERSONAL_ADVICE -> {
                out.add(tools.run(userId, "spending_summary", () -> tools.spending(userId, p)));
                out.add(tools.run(userId, "savings_potential", () -> tools.savings(userId)));
                out.add(tools.run(userId, "finance_health", () -> tools.financeHealth(userId)));
            }
            default -> {
                // KNOWLEDGE_QA: chỉ dùng RAG
            }
        }
        return out;
    }

    /** Câu nối tiếp ngắn được ghép với câu hỏi trước của người dùng để truy xuất (repo AI). */
    static String retrievalQuery(String question, List<ChatMessage> history) {
        if (question.length() >= SHORT_FOLLOW_UP) {
            return question;
        }
        for (int i = history.size() - 1; i >= 0; i--) {
            if ("user".equals(history.get(i).role())) {
                return history.get(i).content() + " " + question;
            }
        }
        return question;
    }

    /** Đoạn tài liệu đánh số [1], [2]… kèm tiêu đề, đề mục, trang (repo AI). */
    public static String contextBlock(List<Retriever.RetrievedChunk> chunks) {
        if (chunks.isEmpty()) {
            return "(không có)";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < chunks.size(); i++) {
            Retriever.RetrievedChunk c = chunks.get(i);
            sb.append('[').append(i + 1).append("] ").append(c.title());
            if (c.heading() != null) {
                sb.append(" — ").append(c.heading());
            }
            if (c.pageNumber() != null) {
                sb.append(" (trang ").append(c.pageNumber()).append(')');
            }
            sb.append('\n').append(c.content()).append("\n\n");
        }
        return sb.toString().trim();
    }

    /** Nguồn RAG: các đoạn được đánh số trong câu trả lời; LLM quên đánh số thì liệt kê mọi đoạn đã dùng. */
    public static List<Map<String, Object>> citations(String answer, List<Retriever.RetrievedChunk> chunks) {
        List<Integer> referenced = new ArrayList<>();
        Matcher m = CITATION.matcher(answer);
        while (m.find()) {
            int n = Integer.parseInt(m.group(1));
            if (n >= 1 && n <= chunks.size() && !referenced.contains(n)) {
                referenced.add(n);
            }
        }
        if (referenced.isEmpty()) {
            for (int i = 1; i <= chunks.size(); i++) {
                referenced.add(i);
            }
        }
        List<Map<String, Object>> out = new ArrayList<>();
        List<String> seenDocs = new ArrayList<>();
        for (int n : referenced) {
            Retriever.RetrievedChunk c = chunks.get(n - 1);
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("id", "src_" + n);
            s.put("type", "rag");
            s.put("number", n);
            s.put("title", c.title());
            s.put("category", c.category());
            s.put("documentId", c.documentId());
            s.put("heading", c.heading());
            s.put("snippet", Text.truncate(c.content().replaceAll("\\s+", " "), 220));
            if (!seenDocs.contains(c.documentId())) {
                seenDocs.add(c.documentId());
                out.add(s);
            }
        }
        return out;
    }

    String retrievalJson(Retriever.Result r) {
        Map<String, Object> node = new LinkedHashMap<>();
        node.put("question", r.question());
        node.put("threshold", r.threshold());
        node.put("sufficient", r.sufficient());
        List<Map<String, Object>> list = new ArrayList<>();
        for (Retriever.RetrievedChunk c : r.candidates()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("chunkId", c.chunkId());
            item.put("documentId", c.documentId());
            item.put("title", c.title());
            item.put("score", c.score());
            item.put("usedInPrompt", r.chunks().stream().anyMatch(u -> u.chunkId().equals(c.chunkId())));
            list.add(item);
        }
        node.put("candidates", list);
        return json.write(node);
    }
}
