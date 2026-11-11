package com.finwise.ai;

import com.finwise.common.ApiException;
import com.finwise.common.Body;
import com.finwise.common.Checks;
import com.finwise.common.ErrorCode;
import com.finwise.common.Lang;
import com.finwise.config.AiProperties;
import com.finwise.entity.ChatbotConfigVersion;
import com.finwise.repo.ChatbotConfigRepo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * ChatbotConfigService (M8, F33): model LLM, prompt template, ngưỡng confidence, số chunk truy xuất. Có phiên bản,
 * khóa lạc quan ({@code expectedVersion}); đổi xong có hiệu lực cho tin nhắn mới ngay, không cần deploy.
 */
@Service
public class ChatbotConfigService {

    public static final double TEMPERATURE = 0.2;
    public static final int TOP_N = 4;

    public record Config(int version, String llmModel, String promptTemplate, double confidenceThreshold, int retrievalTopK) {
        public int topN() {
            return Math.min(TOP_N, retrievalTopK);
        }
    }

    private final ChatbotConfigRepo repo;
    private final AiProperties ai;
    private final Clock clock;
    private volatile Config cached;

    public ChatbotConfigService(ChatbotConfigRepo repo, AiProperties ai, Clock clock) {
        this.repo = repo;
        this.ai = ai;
        this.clock = clock;
    }

    public Config current() {
        Config c = cached;
        if (c == null) {
            c = repo.findFirstByOrderByVersionDesc().map(ChatbotConfigService::toConfig)
                    .orElseGet(() -> new Config(0, ai.chat().model(), Prompts.DEFAULT_TEMPLATE, 0.45, 8));
            cached = c;
        }
        return c;
    }

    private static Config toConfig(ChatbotConfigVersion v) {
        return new Config(v.getVersion(), v.getLlmModel(), v.getPromptTemplate(), v.getConfidenceThreshold(), v.getRetrievalTopK());
    }

    /** Tạo phiên bản 1 khi DB trống. text-embedding-3-large: đoạn liên quan ≈ 0,57–0,72, không liên quan ≈ 0,23–0,33. */
    @Transactional
    public void ensureInitial() {
        if (repo.count() == 0) {
            ChatbotConfigVersion v = new ChatbotConfigVersion();
            v.setVersion(1);
            v.setLlmModel(ai.chat().model());
            v.setPromptTemplate(Prompts.DEFAULT_TEMPLATE);
            v.setConfidenceThreshold(0.45);
            v.setRetrievalTopK(8);
            v.setUpdatedAt(clock.instant());
            v.setUpdatedBy("system");
            repo.save(v);
            cached = null;
        }
    }

    // ---------- ADM-20 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> view() {
        ChatbotConfigVersion v = repo.findFirstByOrderByVersionDesc().orElse(null);
        Config c = current();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("version", c.version());
        m.put("llmModel", c.llmModel());
        m.put("availableModels", ai.availableModelList());
        m.put("embeddingModel", ai.embedding().model());
        m.put("promptTemplate", c.promptTemplate());
        m.put("confidenceThreshold", c.confidenceThreshold());
        m.put("retrievalTopK", c.retrievalTopK());
        m.put("updatedAt", v == null ? null : v.getUpdatedAt());
        m.put("updatedBy", v == null ? null : v.getUpdatedBy());
        return m;
    }

    // ---------- ADM-21 ----------
    @Transactional
    public synchronized Map<String, Object> update(Map<String, Object> raw, String adminEmail) {
        Checks c = new Checks();
        Body b = new Body(raw, c);
        Config cur = current();
        String model = b.has("llmModel") ? b.str("llmModel") : cur.llmModel();
        String template = b.has("promptTemplate") ? b.str("promptTemplate") : cur.promptTemplate();
        Double threshold = b.has("confidenceThreshold") ? b.dbl("confidenceThreshold") : Double.valueOf(cur.confidenceThreshold());
        Integer topK = b.has("retrievalTopK") ? b.intg("retrievalTopK") : Integer.valueOf(cur.retrievalTopK());
        Integer expected = b.intg("expectedVersion");
        List<String> models = ai.availableModelList();
        if (c.required("llmModel", model) && !models.contains(model)) {
            c.outOfRange("llmModel", "Model phải thuộc danh sách availableModels", "llmModel must be one of availableModels");
        }
        if (c.required("promptTemplate", template)) {
            c.maxLength("promptTemplate", template, 20000);
            if (!template.contains("{{user_context}}") || !template.contains("{{retrieved_chunks}}")) {
                c.invalid("promptTemplate", "Prompt phải chứa {{user_context}} và {{retrieved_chunks}}",
                        "promptTemplate must contain {{user_context}} and {{retrieved_chunks}}");
            }
        }
        if (c.required("confidenceThreshold", threshold)) {
            c.range("confidenceThreshold", threshold, 0, 1);
        }
        if (c.required("retrievalTopK", topK)) {
            c.range("retrievalTopK", topK, 1, 20);
        }
        c.throwIfAny();
        if (expected != null && expected != cur.version()) {
            throw new ApiException(ErrorCode.CONFLICT, Lang.t("Cấu hình vừa được người khác sửa (phiên bản " + cur.version() + "). Hãy tải lại",
                    "Configuration was changed by someone else"));
        }
        ChatbotConfigVersion v = new ChatbotConfigVersion();
        v.setVersion(cur.version() + 1);
        v.setLlmModel(model);
        v.setPromptTemplate(template);
        v.setConfidenceThreshold(threshold);
        v.setRetrievalTopK(topK);
        v.setUpdatedAt(clock.instant());
        v.setUpdatedBy(adminEmail);
        repo.save(v);
        repo.flush();
        cached = null;
        return view();
    }
}
