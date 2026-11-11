package com.finwise.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finwise.ai.AiException;
import com.finwise.ai.ChatOrchestrator;
import com.finwise.ai.ChatTools;
import com.finwise.ai.client.ChatMessage;
import com.finwise.ai.client.SpeechToTextClient;
import com.finwise.common.ApiException;
import com.finwise.common.Body;
import com.finwise.common.Checks;
import com.finwise.common.ErrorCode;
import com.finwise.common.Lang;
import com.finwise.common.PageMeta;
import com.finwise.common.RateLimiter;
import com.finwise.common.Text;
import com.finwise.common.Times;
import com.finwise.entity.Conversation;
import com.finwise.entity.Message;
import com.finwise.entity.User;
import com.finwise.repo.ConversationRepo;
import com.finwise.repo.MessageRepo;
import com.finwise.repo.RagDocumentRepo;
import com.finwise.repo.UserRepo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** M7 — ConversationService + MessageService + FeedbackService + SpeechService (CHAT-01 … CHAT-08). */
@Slf4j
@Service
public class ChatService {

    public static final List<String> SUGGESTIONS = List.of("Phân tích chi tiêu", "Đề xuất tiết kiệm", "Chiến lược trả nợ", "Hỏi kiến thức tài chính");
    private static final Set<String> CONTEXT_TYPES = Set.of("transaction", "spending", "debt_strategy", "dashboard", "none");
    private static final int HISTORY_MESSAGES = 6;
    private static final String NEW_TITLE = "Cuộc trò chuyện mới";

    /** Tin nhắn đã kiểm tra, sẵn sàng xử lý. */
    public record Prepared(String userId, String conversationId, String content, String inputMode, String clientMessageId,
                           Message existingUser, Message existingReply) {
    }

    /** Kết quả cuối cùng (sự kiện message.completed). */
    public record Completed(Map<String, Object> userMessage, Map<String, Object> assistantMessage, String conversationTitle) {
    }

    /** Nhận các mốc của một lượt trả lời để đẩy SSE. */
    public interface Listener extends ChatOrchestrator.Sink {
        void created(String userMessageId, String assistantMessageId);

        void sources(List<Map<String, Object>> sources);
    }

    private final ConversationRepo conversations;
    private final MessageRepo messages;
    private final UserRepo users;
    private final RagDocumentRepo documents;
    private final ChatOrchestrator orchestrator;
    private final ChatTools tools;
    private final SpeechToTextClient stt;
    private final RateLimiter rateLimiter;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private final Clock clock;

    public ChatService(ConversationRepo conversations, MessageRepo messages, UserRepo users, RagDocumentRepo documents,
                       ChatOrchestrator orchestrator, ChatTools tools, SpeechToTextClient stt, RateLimiter rateLimiter,
                       AuditService audit, TransactionTemplate tx, ObjectMapper mapper, Clock clock) {
        this.conversations = conversations;
        this.messages = messages;
        this.users = users;
        this.documents = documents;
        this.orchestrator = orchestrator;
        this.tools = tools;
        this.stt = stt;
        this.rateLimiter = rateLimiter;
        this.audit = audit;
        this.tx = tx;
        this.mapper = mapper;
        this.clock = clock;
    }

    Conversation owned(String userId, String id) {
        return conversations.findByIdAndUserId(id, userId).orElseThrow(ApiException::notFound);
    }

    // ---------- CHAT-01 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> list(String userId, String q, Integer page, Integer pageSize) {
        List<Conversation> all = q == null || q.isBlank() ? conversations.findByUserIdOrderByLastMessageAtDesc(userId)
                : conversations.search(userId, Text.fold(q).replace("%", "").replace("_", ""));
        PageMeta.Req req = PageMeta.req(page, pageSize, 30);
        List<Conversation> slice = req.slice(all);
        LocalDate today = Times.today(clock);
        Map<String, List<Map<String, Object>>> groups = new LinkedHashMap<>();
        for (String g : List.of("today", "yesterday", "last7days", "older")) {
            groups.put(g, new ArrayList<>());
        }
        for (Conversation c : slice) {
            LocalDate d = Times.date(c.getLastMessageAt());
            String g = d.equals(today) ? "today" : d.equals(today.minusDays(1)) ? "yesterday"
                    : !d.isBefore(today.minusDays(7)) ? "last7days" : "older";
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", c.getId());
            item.put("title", c.getTitle());
            item.put("lastMessageAt", c.getLastMessageAt());
            item.put("messageCount", c.getMessageCount());
            groups.get(g).add(item);
        }
        Map<String, String> labels = Map.of("today", "Hôm nay", "yesterday", "Hôm qua", "last7days", "7 ngày trước", "older", "Cũ hơn");
        List<Map<String, Object>> data = new ArrayList<>();
        groups.forEach((g, items) -> {
            if (!items.isEmpty() || !"older".equals(g)) {
                Map<String, Object> grp = new LinkedHashMap<>();
                grp.put("group", g);
                grp.put("label", labels.get(g));
                grp.put("items", items);
                data.add(grp);
            }
        });
        return Map.of("data", data, "meta", PageMeta.meta(req, all.size()));
    }

    // ---------- CHAT-02 ----------
    @Transactional
    public Map<String, Object> create(String userId, Map<String, Object> raw) {
        Checks c = new Checks();
        Body b = new Body(raw, c);
        Map<String, Object> context = b.obj("context");
        Map<String, Object> clean = null;
        if (context != null) {
            String type = context.get("type") == null ? "none" : context.get("type").toString();
            if (!CONTEXT_TYPES.contains(type)) {
                c.outOfRange("context.type", "context.type không hợp lệ", "Invalid context.type");
            }
            clean = new LinkedHashMap<>();
            clean.put("type", type);
            if ("transaction".equals(type)) {
                Object txId = context.get("transactionId");
                if (txId == null || tools.transactionContext(userId, txId.toString()) == null) {
                    c.invalid("context.transactionId", "Không tìm thấy giao dịch", "Transaction not found");
                } else {
                    clean.put("transactionId", txId.toString());
                }
            }
            if ("spending".equals(type) && context.get("month") != null) {
                Times.parseMonth("context.month", context.get("month").toString());
                clean.put("month", context.get("month").toString());
            }
        }
        String initial = b.str("initialMessage");
        c.maxLength("initialMessage", initial, 2000);
        c.throwIfAny();
        Instant now = clock.instant();
        Conversation conv = new Conversation();
        conv.setUserId(userId);
        conv.setTitle(NEW_TITLE);
        conv.setTitleAuto(true);
        conv.setContextJson(clean == null || "none".equals(clean.get("type")) ? null : write(clean));
        conv.setSearchText(Text.fold(NEW_TITLE));
        conv.setCreatedAt(now);
        conv.setLastMessageAt(now);
        conversations.save(conv);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", conv.getId());
        out.put("title", conv.getTitle());
        out.put("context", clean == null ? Map.of("type", "none") : clean);
        out.put("createdAt", conv.getCreatedAt());
        out.put("suggestions", SUGGESTIONS);
        out.put("initialMessage", initial);
        return out;
    }

    // ---------- CHAT-03 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> get(String userId, String id) {
        Conversation c = owned(userId, id);
        List<Message> list = messages.findByConversationIdOrderByCreatedAtAsc(c.getId());
        Set<String> docIds = new HashSet<>();
        List<List<Map<String, Object>>> sourcesPer = new ArrayList<>();
        for (Message m : list) {
            List<Map<String, Object>> s = sources(m);
            sourcesPer.add(s);
            s.stream().filter(x -> x.get("documentId") != null).forEach(x -> docIds.add(x.get("documentId").toString()));
        }
        Set<String> existing = new HashSet<>();
        documents.findAllById(docIds).forEach(d -> existing.add(d.getId()));
        List<Map<String, Object>> views = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            views.add(view(list.get(i), sourcesPer.get(i), existing));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", c.getId());
        out.put("title", c.getTitle());
        out.put("context", c.getContextJson() == null ? Map.of("type", "none") : read(c.getContextJson()));
        out.put("createdAt", c.getCreatedAt());
        out.put("messages", views);
        return out;
    }

    List<Map<String, Object>> sources(Message m) {
        if (m.getSourcesJson() == null) {
            return List.of();
        }
        try {
            return mapper.readValue(m.getSourcesJson(), new TypeReference<List<Map<String, Object>>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    Map<String, Object> view(Message m, List<Map<String, Object>> sources, Set<String> existingDocs) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", m.getId());
        v.put("role", m.getRole());
        v.put("content", m.getContent());
        if ("user".equals(m.getRole())) {
            v.put("inputMode", m.getInputMode());
        } else {
            v.put("intent", m.getIntent());
            List<Map<String, Object>> s = new ArrayList<>();
            for (Map<String, Object> src : sources) {
                Map<String, Object> copy = new LinkedHashMap<>(src);
                if (existingDocs != null && copy.get("documentId") != null) {
                    copy.put("documentDeleted", !existingDocs.contains(copy.get("documentId").toString()));
                }
                s.add(copy);
            }
            v.put("sources", s);
            v.put("feedback", m.getFeedbackRating());
        }
        v.put("createdAt", m.getCreatedAt());
        return v;
    }

    // ---------- CHAT-04 ----------
    @Transactional
    public Map<String, Object> rename(String userId, String id, Map<String, Object> raw) {
        Conversation c = owned(userId, id);
        String title = raw.get("title") == null ? null : raw.get("title").toString().trim();
        Checks ch = new Checks();
        if (ch.required("title", title)) {
            ch.maxLength("title", title, 120);
        }
        ch.throwIfAny();
        c.setTitle(title);
        c.setTitleAuto(false);
        reindex(c);
        return Map.of("id", c.getId(), "title", c.getTitle());
    }

    // ---------- CHAT-05 ----------
    @Transactional
    public void delete(String userId, String id) {
        Conversation c = owned(userId, id);
        conversations.delete(c);
    }

    // ---------- CHAT-06 ----------
    @Transactional(readOnly = true)
    public Prepared prepare(String userId, String conversationId, Map<String, Object> raw) {
        Conversation c = owned(userId, conversationId);
        Checks ch = new Checks();
        Body b = new Body(raw, ch);
        String content = b.str("content");
        String mode = b.str("inputMode");
        String clientId = b.str("clientMessageId");
        if (ch.required("content", content)) {
            ch.maxLength("content", content, 2000);
        }
        if (mode != null && !List.of("text", "voice").contains(mode)) {
            ch.outOfRange("inputMode", "inputMode phải là text hoặc voice", "inputMode must be text or voice");
        }
        ch.maxLength("clientMessageId", clientId, 100);
        ch.throwIfAny();
        Message existingUser = null;
        Message existingReply = null;
        if (clientId != null) {
            existingUser = messages.findFirstByConversationIdAndClientMessageId(c.getId(), clientId).orElse(null);
            if (existingUser != null) {
                List<Message> all = messages.findByConversationIdOrderByCreatedAtAsc(c.getId());
                int idx = all.indexOf(existingUser);
                for (int i = idx + 1; i < all.size(); i++) {
                    if ("assistant".equals(all.get(i).getRole())) {
                        existingReply = all.get(i);
                        break;
                    }
                    if ("user".equals(all.get(i).getRole())) {
                        break;
                    }
                }
            }
        }
        if (existingReply == null) {
            rateLimiter.check("chat:" + userId, 20, Duration.ofMinutes(1));
        }
        return new Prepared(userId, c.getId(), content, mode == null ? "text" : mode, clientId, existingUser, existingReply);
    }

    /** Xử lý một lượt hỏi đáp. Lỗi AI được ném ra (controller chuyển thành sự kiện {@code error}). */
    public Completed run(Prepared p, Listener listener) {
        if (p.existingReply() != null) {
            // Gửi lại cùng clientMessageId: trả kết quả cũ, không tạo trùng
            listener.created(p.existingUser().getId(), p.existingReply().getId());
            Conversation c = conversations.findById(p.conversationId()).orElseThrow(ApiException::notFound);
            listener.sources(sources(p.existingReply()));
            return new Completed(view(p.existingUser(), List.of(), null), view(p.existingReply(), sources(p.existingReply()), null), c.getTitle());
        }
        long started = System.nanoTime();
        String userMessageId = com.finwise.common.Ids.uuid();
        String assistantId = com.finwise.common.Ids.uuid();
        Message userMsg = tx.execute(s -> {
            Conversation c = conversations.findById(p.conversationId()).orElseThrow(ApiException::notFound);
            Message m = new Message();
            m.setId(userMessageId);
            m.setConversationId(c.getId());
            m.setUserId(p.userId());
            m.setRole("user");
            m.setContent(p.content().trim());
            m.setInputMode(p.inputMode());
            m.setClientMessageId(p.clientMessageId());
            m.setCreatedAt(clock.instant());
            messages.save(m);
            c.setMessageCount(c.getMessageCount() + 1);
            c.setLastMessageAt(m.getCreatedAt());
            return m;
        });
        listener.created(userMessageId, assistantId);
        Conversation conv = conversations.findById(p.conversationId()).orElseThrow(ApiException::notFound);
        List<ChatMessage> history = history(conv.getId(), userMessageId);
        Map<String, Object> context = context(p.userId(), conv);
        String userName = users.findById(p.userId()).map(User::getFullName).orElse(null);
        ChatOrchestrator.Answer answer;
        try {
            answer = orchestrator.answer(p.userId(), firstName(userName), p.content().trim(), history, context, listener);
        } catch (AiException e) {
            audit.error(p.userId(), "chat.message", "Trợ lý AI lỗi: " + e.kind(), null);
            throw e;
        }
        listener.sources(answer.sources());
        int latency = (int) ((System.nanoTime() - started) / 1_000_000);
        Message reply = tx.execute(s -> {
            Conversation c = conversations.findById(p.conversationId()).orElseThrow(ApiException::notFound);
            Message m = new Message();
            m.setId(assistantId);
            m.setConversationId(c.getId());
            m.setUserId(p.userId());
            m.setRole("assistant");
            m.setContent(answer.content());
            m.setIntent(answer.intent());
            m.setSourcesJson(write(answer.sources()));
            m.setRetrievalJson(answer.retrievalJson());
            m.setLatencyMs(latency);
            m.setCreatedAt(clock.instant());
            messages.save(m);
            c.setMessageCount(c.getMessageCount() + 1);
            c.setLastMessageAt(m.getCreatedAt());
            if (c.isTitleAuto() && NEW_TITLE.equals(c.getTitle())) {
                String t = answer.title() != null && !answer.title().isBlank() ? answer.title() : p.content().trim();
                c.setTitle(Text.truncate(t.replaceAll("\\s+", " ").replaceAll("[\"*#]", ""), 60));
            }
            reindex(c);
            return m;
        });
        audit.info(p.userId(), "chat.message", "Hỏi trợ lý AI (" + answer.intent() + ", " + latency + " ms)");
        Conversation c = conversations.findById(p.conversationId()).orElseThrow(ApiException::notFound);
        return new Completed(view(userMsg, List.of(), null), view(reply, answer.sources(), null), c.getTitle());
    }

    private static String firstName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return null;
        }
        String[] parts = fullName.trim().split("\\s+");
        return parts.length >= 2 ? parts[parts.length - 2] + " " + parts[parts.length - 1] : parts[0];
    }

    List<ChatMessage> history(String conversationId, String excludeId) {
        List<Message> all = messages.findByConversationIdOrderByCreatedAtAsc(conversationId).stream()
                .filter(m -> !m.getId().equals(excludeId)).toList();
        List<Message> last = all.subList(Math.max(0, all.size() - HISTORY_MESSAGES), all.size());
        List<ChatMessage> out = new ArrayList<>();
        for (Message m : last) {
            out.add("user".equals(m.getRole()) ? ChatMessage.user(m.getContent()) : ChatMessage.assistant(m.getContent()));
        }
        return out;
    }

    private Map<String, Object> context(String userId, Conversation c) {
        if (c.getContextJson() == null) {
            return null;
        }
        Map<String, Object> ctx = read(c.getContextJson());
        Map<String, Object> out = new LinkedHashMap<>(ctx);
        if ("transaction".equals(ctx.get("type")) && ctx.get("transactionId") != null) {
            Map<String, Object> t = tools.transactionContext(userId, ctx.get("transactionId").toString());
            if (t != null) {
                out.put("transaction", t);
                out.put("hint", "Người dùng mở trợ lý từ màn chi tiết giao dịch này.");
            }
        }
        if ("debt_strategy".equals(ctx.get("type"))) {
            out.put("hint", "Người dùng mở trợ lý từ màn Chiến lược trả nợ.");
        }
        if ("spending".equals(ctx.get("type"))) {
            out.put("hint", "Người dùng mở trợ lý từ màn Phân tích chi tiêu" + (ctx.get("month") == null ? "" : " tháng " + ctx.get("month")) + ".");
        }
        return out;
    }

    private void reindex(Conversation c) {
        StringBuilder sb = new StringBuilder(Text.fold(c.getTitle()));
        for (Message m : messages.findByConversationIdOrderByCreatedAtAsc(c.getId())) {
            sb.append(' ').append(Text.fold(m.getContent()));
            if (sb.length() > 90_000) {
                break;
            }
        }
        c.setSearchText(sb.length() > 99_000 ? sb.substring(0, 99_000) : sb.toString());
    }

    // ---------- CHAT-07 ----------
    @Transactional
    public Map<String, Object> feedback(String userId, String messageId, Map<String, Object> raw) {
        Message m = messages.findByIdAndUserId(messageId, userId).orElseThrow(ApiException::notFound);
        if (!"assistant".equals(m.getRole())) {
            throw ApiException.field("messageId", "OUT_OF_RANGE", Lang.t("Chỉ đánh giá được câu trả lời của trợ lý", "Only assistant messages can be rated"));
        }
        Object rating = raw.get("rating");
        String comment = raw.get("comment") == null ? null : raw.get("comment").toString();
        Checks c = new Checks();
        if (rating != null && !List.of("up", "down").contains(rating.toString())) {
            c.outOfRange("rating", "rating phải là up, down hoặc null", "rating must be up, down or null");
        }
        c.maxLength("comment", comment, 500);
        c.throwIfAny();
        m.setFeedbackRating(rating == null ? null : rating.toString());
        m.setFeedbackComment(rating == null ? null : comment);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("messageId", m.getId());
        out.put("rating", m.getFeedbackRating());
        return out;
    }

    // ---------- CHAT-08 ----------
    public Map<String, Object> transcribe(String userId, MultipartFile audio, String language) {
        if (audio == null || audio.isEmpty()) {
            throw ApiException.field("audio", "REQUIRED", Lang.t("Thiếu tệp âm thanh", "audio is required"));
        }
        if (audio.getSize() > 5L * 1024 * 1024) {
            throw new ApiException(ErrorCode.PAYLOAD_TOO_LARGE, Lang.t("Âm thanh tối đa 5 MB / 60 giây", "Audio must be ≤ 5 MB"));
        }
        String name = audio.getOriginalFilename() == null ? "audio.webm" : audio.getOriginalFilename().toLowerCase();
        String type = audio.getContentType() == null ? "" : audio.getContentType().toLowerCase();
        boolean ok = type.contains("webm") || type.contains("ogg") || type.contains("wav") || type.contains("mpeg") || type.contains("mp3")
                || name.matches(".*\\.(webm|ogg|wav|mp3)$");
        if (!ok) {
            throw new ApiException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, Lang.t("Chỉ nhận webm, ogg, wav, mp3", "Only webm, ogg, wav, mp3"));
        }
        rateLimiter.check("stt:" + userId, 20, Duration.ofMinutes(1));
        if (!stt.sttAvailable()) {
            throw new ApiException(ErrorCode.LLM_UNAVAILABLE, Lang.t("Chưa cấu hình dịch vụ nhận dạng giọng nói; hãy dùng micro của trình duyệt (Web Speech API)",
                    "Speech-to-text is not configured; use the browser Web Speech API"));
        }
        byte[] bytes;
        try {
            bytes = audio.getBytes();
        } catch (IOException e) {
            throw new ApiException(ErrorCode.BAD_REQUEST);
        }
        String text;
        try {
            // Âm thanh chỉ giữ trong bộ nhớ, không lưu xuống đĩa
            text = stt.transcribe(bytes, name, language == null || language.isBlank() ? "vi" : language);
        } catch (AiException e) {
            throw e.toApi();
        }
        if (text == null || text.isBlank()) {
            throw new ApiException(ErrorCode.SPEECH_NOT_RECOGNIZED);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("text", text.trim());
        out.put("confidence", null);
        return out;
    }

    private String write(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            return null;
        }
    }

    private Map<String, Object> read(String json) {
        try {
            return mapper.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            return Map.of();
        }
    }
}
