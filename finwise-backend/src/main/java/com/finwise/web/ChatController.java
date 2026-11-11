package com.finwise.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finwise.ai.AiException;
import com.finwise.common.ApiException;
import com.finwise.common.ApiResponse;
import com.finwise.common.ErrorCode;
import com.finwise.security.AuthUser;
import com.finwise.service.ChatService;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;

/** CHAT-01 … CHAT-08. CHAT-06 trả luồng SSE (mặc định) hoặc JSON khi {@code Accept: application/json}. */
@Slf4j
@RestController
public class ChatController {

    private static final long SSE_TIMEOUT_MS = 180_000;

    private final ChatService chat;
    private final ExecutorService executor;
    private final ObjectMapper mapper;

    public ChatController(ChatService chat, ExecutorService backgroundExecutor, ObjectMapper mapper) {
        this.chat = chat;
        this.executor = backgroundExecutor;
        this.mapper = mapper;
    }

    @GetMapping("/chat/conversations")
    public ApiResponse list(@AuthenticationPrincipal AuthUser u, @RequestParam(required = false) String q,
                            @RequestParam(required = false) Integer page, @RequestParam(required = false) Integer pageSize) {
        Map<String, Object> r = chat.list(u.id(), q, page, pageSize);
        return ApiResponse.of(r.get("data"), r.get("meta"));
    }

    @PostMapping("/chat/conversations")
    public ResponseEntity<ApiResponse> create(@AuthenticationPrincipal AuthUser u, @RequestBody(required = false) Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(chat.create(u.id(), body == null ? Map.of() : body)));
    }

    @GetMapping("/chat/conversations/{conversationId}")
    public ApiResponse get(@AuthenticationPrincipal AuthUser u, @PathVariable String conversationId) {
        return ApiResponse.of(chat.get(u.id(), conversationId));
    }

    @PatchMapping("/chat/conversations/{conversationId}")
    public ApiResponse rename(@AuthenticationPrincipal AuthUser u, @PathVariable String conversationId, @RequestBody Map<String, Object> body) {
        return ApiResponse.of(chat.rename(u.id(), conversationId, body));
    }

    @DeleteMapping("/chat/conversations/{conversationId}")
    public ResponseEntity<Void> delete(@AuthenticationPrincipal AuthUser u, @PathVariable String conversationId) {
        chat.delete(u.id(), conversationId);
        return ResponseEntity.noContent().build();
    }

    /** CHAT-06: lỗi trước khi luồng bắt đầu (404, 422, 429) trả JSON thường; lỗi giữa luồng đi qua sự kiện {@code error}. */
    @PostMapping("/chat/conversations/{conversationId}/messages")
    public SseEmitter send(@AuthenticationPrincipal AuthUser u, @PathVariable String conversationId, @RequestBody Map<String, Object> body,
                           @RequestHeader(value = "Accept", required = false) String accept, HttpServletResponse response) throws IOException {
        ChatService.Prepared prepared = chat.prepare(u.id(), conversationId, body);
        boolean json = accept != null && accept.contains(MediaType.APPLICATION_JSON_VALUE) && !accept.contains(MediaType.TEXT_EVENT_STREAM_VALUE);
        if (json) {
            ChatService.Completed c;
            try {
                c = chat.run(prepared, new NoopListener());
            } catch (AiException e) {
                throw e.toApi();
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("userMessage", c.userMessage());
            data.put("assistantMessage", c.assistantMessage());
            data.put("conversationTitle", c.conversationTitle());
            response.setStatus(200);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setCharacterEncoding("UTF-8");
            mapper.writeValue(response.getOutputStream(), ApiResponse.of(data));
            return null;
        }
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("X-Accel-Buffering", "no");
        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        SseListener listener = new SseListener(emitter);
        executor.submit(() -> {
            try {
                ChatService.Completed c = chat.run(prepared, listener);
                Map<String, Object> done = new LinkedHashMap<>();
                done.put("message", c.assistantMessage());
                done.put("conversationTitle", c.conversationTitle());
                listener.send("message.completed", done);
                emitter.complete();
            } catch (AiException e) {
                listener.error(e.toApi());
            } catch (ApiException e) {
                listener.error(e);
            } catch (Exception e) {
                log.error("Lỗi khi trả lời chat", e);
                listener.error(new ApiException(ErrorCode.INTERNAL_ERROR));
            }
        });
        return emitter;
    }

    @PostMapping("/chat/messages/{messageId}/feedback")
    public ApiResponse feedback(@AuthenticationPrincipal AuthUser u, @PathVariable String messageId, @RequestBody Map<String, Object> body) {
        return ApiResponse.of(chat.feedback(u.id(), messageId, body));
    }

    @PostMapping("/chat/voice/transcribe")
    public ApiResponse transcribe(@AuthenticationPrincipal AuthUser u, @RequestParam(value = "audio", required = false) MultipartFile audio,
                                  @RequestParam(value = "language", required = false) String language) {
        return ApiResponse.of(chat.transcribe(u.id(), audio, language));
    }

    /** Đẩy các sự kiện SSE theo API_CONTRACT CHAT-06. */
    static final class SseListener implements ChatService.Listener {
        private final SseEmitter emitter;
        private volatile boolean closed;

        SseListener(SseEmitter emitter) {
            this.emitter = emitter;
            emitter.onCompletion(() -> closed = true);
            emitter.onTimeout(() -> closed = true);
            emitter.onError(e -> closed = true);
        }

        void send(String event, Object data) {
            if (closed) {
                return;
            }
            try {
                emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException e) {
                closed = true;
            }
        }

        void error(ApiException e) {
            send("error", Map.of("code", e.code().name(), "message", e.getMessage()));
            if (!closed) {
                emitter.complete();
            }
        }

        @Override
        public void created(String userMessageId, String assistantMessageId) {
            send("message.created", Map.of("userMessageId", userMessageId, "assistantMessageId", assistantMessageId));
        }

        @Override
        public void sources(List<Map<String, Object>> sources) {
            send("sources", Map.of("sources", sources));
        }

        @Override
        public void status(String phase) {
            send("status", Map.of("phase", phase));
        }

        @Override
        public void token(String delta) {
            send("token", Map.of("delta", delta));
        }

        @Override
        public boolean streaming() {
            return true;
        }
    }

    static final class NoopListener implements ChatService.Listener {
        @Override
        public void created(String userMessageId, String assistantMessageId) {
        }

        @Override
        public void sources(List<Map<String, Object>> sources) {
        }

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
    }
}
