package com.finwise.web.admin;

import com.finwise.ai.ChatbotConfigService;
import com.finwise.common.ApiException;
import com.finwise.common.ApiResponse;
import com.finwise.common.ErrorCode;
import com.finwise.repo.UserRepo;
import com.finwise.security.AuthUser;
import com.finwise.service.AdminService;
import com.finwise.service.AuditService;
import com.finwise.service.RagService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

/** M8 — ADM-01 … ADM-23. Mọi đường dẫn /admin/** yêu cầu role="admin" (SecurityConfig). */
@RestController
public class AdminController {

    private final AdminService admin;
    private final RagService rag;
    private final ChatbotConfigService config;
    private final AuditService audit;
    private final UserRepo users;

    public AdminController(AdminService admin, RagService rag, ChatbotConfigService config, AuditService audit, UserRepo users) {
        this.admin = admin;
        this.rag = rag;
        this.config = config;
        this.audit = audit;
        this.users = users;
    }

    // ----- Thống kê (A1) -----
    @GetMapping("/admin/stats/overview")
    public ApiResponse overview(@RequestParam(required = false) String range) {
        return ApiResponse.of(admin.overview(range));
    }

    @GetMapping("/admin/stats/new-users")
    public ApiResponse newUsers(@RequestParam(required = false) String granularity, @RequestParam(required = false) Integer limit) {
        return ApiResponse.of(admin.newUsers(granularity, limit));
    }

    @GetMapping("/admin/stats/conversations")
    public ApiResponse conversations(@RequestParam(required = false) Integer days) {
        return ApiResponse.of(admin.conversationStats(days));
    }

    @GetMapping("/admin/stats/top-questions")
    public ApiResponse topQuestions(@RequestParam(required = false) Integer limit, @RequestParam(required = false) Integer days) {
        return ApiResponse.of(admin.topQuestions(limit, days));
    }

    @GetMapping("/admin/stats/system-health")
    public ApiResponse systemHealth() {
        return ApiResponse.of(admin.systemHealth());
    }

    // ----- Người dùng (A2) -----
    @GetMapping("/admin/users")
    public ApiResponse users(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
                             @RequestParam(required = false) String registeredFrom, @RequestParam(required = false) String registeredTo,
                             @RequestParam(required = false) String sort, @RequestParam(required = false) Integer page,
                             @RequestParam(required = false) Integer pageSize) {
        Map<String, Object> r = admin.users(q, status, registeredFrom, registeredTo, sort, page, pageSize);
        return ApiResponse.of(r.get("data"), r.get("meta"));
    }

    @GetMapping("/admin/users/export")
    public ResponseEntity<byte[]> exportUsers(@RequestParam(required = false) String q, @RequestParam(required = false) String status,
                                              @RequestParam(required = false) String registeredFrom,
                                              @RequestParam(required = false) String registeredTo, @RequestParam(required = false) String sort) {
        return admin.exportUsers(q, status, registeredFrom, registeredTo, sort);
    }

    @GetMapping("/admin/users/{userId}")
    public ApiResponse user(@PathVariable String userId) {
        return ApiResponse.of(admin.user(userId));
    }

    @PatchMapping("/admin/users/{userId}/status")
    public ApiResponse status(@AuthenticationPrincipal AuthUser u, @PathVariable String userId, @RequestBody Map<String, Object> body) {
        return ApiResponse.of(admin.setStatus(u.id(), userId, body));
    }

    // ----- Kho tri thức RAG (A3) -----
    @GetMapping("/admin/rag/stats")
    public ApiResponse ragStats() {
        return ApiResponse.of(rag.stats());
    }

    @GetMapping("/admin/rag/documents")
    public ApiResponse documents(@RequestParam(required = false) String status, @RequestParam(required = false) String categoryId,
                                 @RequestParam(required = false) String q, @RequestParam(required = false) Integer page,
                                 @RequestParam(required = false) Integer pageSize) {
        Map<String, Object> r = rag.list(status, categoryId, q, page, pageSize);
        return ApiResponse.of(r.get("data"), r.get("meta"));
    }

    @PostMapping("/admin/rag/documents")
    public ResponseEntity<ApiResponse> upload(@AuthenticationPrincipal AuthUser u, @RequestParam(value = "file", required = false) MultipartFile file,
                                              @RequestParam(value = "categoryId", required = false) String categoryId,
                                              @RequestParam(value = "title", required = false) String title) {
        if (file == null) {
            throw ApiException.field("file", "REQUIRED", "Vui lòng chọn tệp");
        }
        if (file.getSize() > RagService.MAX_BYTES) {
            throw new ApiException(ErrorCode.PAYLOAD_TOO_LARGE);
        }
        try {
            return ResponseEntity.status(HttpStatus.ACCEPTED)
                    .body(ApiResponse.of(rag.upload(u.id(), file.getBytes(), file.getOriginalFilename(), categoryId, title)));
        } catch (IOException e) {
            throw new ApiException(ErrorCode.BAD_REQUEST);
        }
    }

    @GetMapping("/admin/rag/documents/{documentId}")
    public ApiResponse document(@PathVariable String documentId, @RequestParam(required = false) Integer page,
                                @RequestParam(required = false) Integer pageSize) {
        return ApiResponse.of(rag.detail(documentId, page, pageSize));
    }

    @PatchMapping("/admin/rag/documents/{documentId}")
    public ApiResponse updateDocument(@AuthenticationPrincipal AuthUser u, @PathVariable String documentId, @RequestBody Map<String, Object> body) {
        return ApiResponse.of(rag.update(u.id(), documentId, body));
    }

    @PostMapping("/admin/rag/documents/{documentId}/reindex")
    public ResponseEntity<ApiResponse> reindex(@AuthenticationPrincipal AuthUser u, @PathVariable String documentId) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(rag.reindex(u.id(), documentId)));
    }

    @DeleteMapping("/admin/rag/documents/{documentId}")
    public ResponseEntity<Void> deleteDocument(@AuthenticationPrincipal AuthUser u, @PathVariable String documentId) {
        rag.delete(u.id(), documentId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/admin/rag/reindex-all")
    public ResponseEntity<ApiResponse> reindexAll(@AuthenticationPrincipal AuthUser u) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.of(rag.reindexAll(u.id())));
    }

    @GetMapping("/admin/rag/categories")
    public ApiResponse categories() {
        return ApiResponse.of(rag.categoriesList());
    }

    @PostMapping("/admin/rag/categories")
    public ResponseEntity<ApiResponse> createCategory(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.of(rag.createCategory(u.id(), body)));
    }

    // ----- Cấu hình chatbot (F33) -----
    @GetMapping("/admin/chatbot-config")
    public ApiResponse chatbotConfig() {
        return ApiResponse.of(config.view());
    }

    @PutMapping("/admin/chatbot-config")
    public ApiResponse updateChatbotConfig(@AuthenticationPrincipal AuthUser u, @RequestBody Map<String, Object> body) {
        String email = users.findById(u.id()).map(x -> x.getEmail()).orElse(u.id());
        Map<String, Object> result = config.update(body, email);
        audit.info(u.id(), "admin.chatbot_config", "Cập nhật cấu hình chatbot lên phiên bản " + result.get("version"),
                Map.of("llmModel", result.get("llmModel"), "retrievalTopK", result.get("retrievalTopK"),
                        "confidenceThreshold", result.get("confidenceThreshold")));
        return ApiResponse.of(result);
    }

    // ----- Nhật ký (A4) -----
    @GetMapping("/admin/logs")
    public ApiResponse logs(@RequestParam(required = false) String event, @RequestParam(required = false) String userId,
                            @RequestParam(required = false) String from, @RequestParam(required = false) String to,
                            @RequestParam(required = false) String level, @RequestParam(required = false) Integer page,
                            @RequestParam(required = false) Integer pageSize) {
        Map<String, Object> r = admin.logs(event, userId, from, to, level, page, pageSize);
        return ApiResponse.of(r.get("data"), r.get("meta"));
    }

    @GetMapping("/admin/logs/export")
    public ResponseEntity<byte[]> exportLogs(@RequestParam(required = false) String event, @RequestParam(required = false) String userId,
                                             @RequestParam(required = false) String from, @RequestParam(required = false) String to,
                                             @RequestParam(required = false) String level) {
        return admin.exportLogs(event, userId, from, to, level);
    }
}
