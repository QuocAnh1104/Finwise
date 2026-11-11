package com.finwise.ai;

import com.finwise.ai.client.ChatMessage;
import com.finwise.ai.client.LlmClient;
import com.finwise.ai.rag.Retriever;
import com.finwise.service.AiNarration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Cài đặt {@link AiNarration}: LLM chỉ diễn đạt số do code tính; lỗi thì trả rỗng để API vẫn trả số liệu. */
@Slf4j
@Component
public class Narrator implements AiNarration {

    private final LlmClient llm;
    private final Retriever retriever;
    private final ChatbotConfigService config;
    private final JsonSupport json;

    public Narrator(LlmClient llm, Retriever retriever, ChatbotConfigService config, JsonSupport json) {
        this.llm = llm;
        this.retriever = retriever;
        this.config = config;
        this.json = json;
    }

    @Override
    public Optional<Map<String, Object>> debtStrategyAdvice(Map<String, Object> comparison) {
        if (!llm.available()) {
            return Optional.empty();
        }
        try {
            ChatbotConfigService.Config cfg = config.current();
            List<Retriever.RetrievedChunk> chunks = List.of();
            if (retriever.available()) {
                try {
                    chunks = retriever.retrieve("Chiến lược trả nợ Avalanche và Snowball, nên trả khoản nợ nào trước",
                            cfg.retrievalTopK(), 2, cfg.confidenceThreshold()).chunks();
                } catch (AiException e) {
                    log.debug("RAG cho lời khuyên trả nợ lỗi: {}", e.kind());
                }
            }
            String prompt = Prompts.DEBT_ADVICE.formatted(json.pretty(comparison), ChatOrchestrator.contextBlock(chunks));
            String text = llm.chat(cfg.llmModel(), List.of(ChatMessage.system(prompt),
                    ChatMessage.user("Nhận định kết quả so sánh chiến lược trả nợ của tôi.")), ChatbotConfigService.TEMPERATURE).trim();
            if (text.isBlank()) {
                return Optional.empty();
            }
            List<Map<String, Object>> sources = chunks.isEmpty() ? List.of() : ChatOrchestrator.citations(text, chunks);
            return Optional.of(Map.of("text", text, "sources", sources));
        } catch (AiException e) {
            log.info("Không tạo được lời khuyên AI cho DEBT-09 ({})", e.kind());
            return Optional.empty();
        }
    }

    @Override
    public Optional<String> insight(String instruction, Object data) {
        if (!llm.available()) {
            return Optional.empty();
        }
        try {
            String prompt = Prompts.INSIGHT.formatted(instruction, json.pretty(data));
            String text = llm.chat(config.current().llmModel(), List.of(ChatMessage.system(prompt),
                    ChatMessage.user("Viết nhận định.")), ChatbotConfigService.TEMPERATURE);
            String clean = text == null ? "" : text.replaceAll("[*_#`]", "").replaceAll("^\"|\"$", "").trim();
            if (clean.isEmpty() || clean.length() > 600) {
                return Optional.empty();
            }
            return Optional.of(clean);
        } catch (AiException e) {
            return Optional.empty();
        }
    }
}
