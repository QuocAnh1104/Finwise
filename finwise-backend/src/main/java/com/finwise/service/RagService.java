package com.finwise.service;

import com.finwise.ai.AiException;
import com.finwise.ai.client.EmbeddingClient;
import com.finwise.ai.rag.TextChunker;
import com.finwise.ai.rag.TextExtractor;
import com.finwise.ai.rag.TextSection;
import com.finwise.ai.rag.VectorStore;
import com.finwise.common.ApiException;
import com.finwise.common.Body;
import com.finwise.common.Checks;
import com.finwise.common.ErrorCode;
import com.finwise.common.Ids;
import com.finwise.common.Lang;
import com.finwise.common.PageMeta;
import com.finwise.common.Text;
import com.finwise.entity.RagCategory;
import com.finwise.entity.RagChunk;
import com.finwise.entity.RagDocument;
import com.finwise.repo.RagCategoryRepo;
import com.finwise.repo.RagChunkRepo;
import com.finwise.repo.RagDocumentRepo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * RagIngestionPipeline + RagCatalogService (M8, F31): trích văn bản (PDF / DOCX / MD / TXT) → làm sạch → tách chunk
 * (~500 token, chồng lấp ~10%, dùng TextChunker của repo AI) → embedding → lưu vector. Chạy nền; trạng thái
 * processing → indexed | failed (kèm lý do đọc được).
 */
@Slf4j
@Service
public class RagService {

    public static final long MAX_BYTES = 20L * 1024 * 1024;
    private static final Set<String> TYPES = Set.of("pdf", "txt", "md", "docx");
    private static final int EMBED_BATCH = 32;

    private final RagDocumentRepo documents;
    private final RagChunkRepo chunks;
    private final RagCategoryRepo categories;
    private final TextExtractor extractor;
    private final TextChunker chunker;
    private final EmbeddingClient embeddings;
    private final VectorStore vectors;
    private final StorageService storage;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final ExecutorService executor;
    private final Clock clock;
    private final AtomicReference<Map<String, Object>> reindexJob = new AtomicReference<>();

    public RagService(RagDocumentRepo documents, RagChunkRepo chunks, RagCategoryRepo categories, TextExtractor extractor,
                      TextChunker chunker, EmbeddingClient embeddings, VectorStore vectors, StorageService storage, AuditService audit,
                      TransactionTemplate tx, ExecutorService backgroundExecutor, Clock clock) {
        this.documents = documents;
        this.chunks = chunks;
        this.categories = categories;
        this.extractor = extractor;
        this.chunker = chunker;
        this.embeddings = embeddings;
        this.vectors = vectors;
        this.storage = storage;
        this.audit = audit;
        this.tx = tx;
        this.executor = backgroundExecutor;
        this.clock = clock;
    }

    Map<String, Object> view(RagDocument d, Map<String, String> catNames) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("title", d.getTitle());
        m.put("fileName", d.getFileName());
        m.put("fileType", d.getFileType());
        m.put("sizeBytes", d.getSizeBytes());
        m.put("category", d.getCategoryId() == null ? null : Map.of("id", d.getCategoryId(), "name", catNames.getOrDefault(d.getCategoryId(), "")));
        m.put("uploadedAt", d.getUploadedAt());
        m.put("indexedAt", d.getIndexedAt());
        m.put("status", d.getStatus());
        m.put("chunkCount", d.getChunkCount());
        m.put("errorMessage", d.getErrorMessage());
        return m;
    }

    Map<String, String> catNames() {
        Map<String, String> m = new LinkedHashMap<>();
        categories.findAll().forEach(c -> m.put(c.getId(), c.getName()));
        return m;
    }

    // ---------- ADM-10 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> stats() {
        long total = documents.count();
        long indexed = documents.countByStatus("indexed");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("documentCount", total);
        m.put("chunkCount", documents.indexedChunkCount());
        m.put("lastIndexedAt", documents.lastIndexedAt());
        m.put("coveragePercent", total == 0 ? 0.0 : Math.round(indexed * 1000.0 / total) / 10.0);
        m.put("indexedCount", indexed);
        m.put("failedCount", documents.countByStatus("failed"));
        m.put("processingCount", documents.countByStatus("processing"));
        m.put("embeddingModel", embeddings.modelName());
        m.put("embeddingAvailable", embeddings.embeddingAvailable());
        return m;
    }

    // ---------- ADM-11 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> list(String status, String categoryId, String q, Integer page, Integer pageSize) {
        String query = q == null ? null : Text.fold(q);
        List<RagDocument> all = documents.findAllByOrderByUploadedAtDesc().stream()
                .filter(d -> status == null || status.isBlank() || "all".equals(status) || status.equals(d.getStatus()))
                .filter(d -> categoryId == null || categoryId.isBlank() || categoryId.equals(d.getCategoryId()))
                .filter(d -> query == null || Text.fold(d.getTitle() + " " + d.getFileName()).contains(query))
                .toList();
        PageMeta.Req req = PageMeta.req(page, pageSize, 20);
        Map<String, String> names = catNames();
        return Map.of("data", req.slice(all).stream().map(d -> view(d, names)).toList(), "meta", PageMeta.meta(req, all.size()));
    }

    // ---------- ADM-12 ----------
    public Map<String, Object> upload(String adminId, byte[] content, String fileName, String categoryId, String title) {
        if (content == null || content.length == 0) {
            throw ApiException.field("file", "REQUIRED", Lang.t("Vui lòng chọn tệp", "file is required"));
        }
        if (content.length > MAX_BYTES) {
            throw new ApiException(ErrorCode.PAYLOAD_TOO_LARGE, Lang.t("Tệp tối đa 20 MB", "File must be ≤ 20 MB"));
        }
        String ext = fileName == null || !fileName.contains(".") ? "" : fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!TYPES.contains(ext)) {
            throw new ApiException(ErrorCode.UNSUPPORTED_MEDIA_TYPE, Lang.t("Chỉ nhận PDF, TXT, MD, DOCX", "Only PDF, TXT, MD, DOCX"));
        }
        if (categoryId != null && !categoryId.isBlank() && !categories.existsById(categoryId)) {
            throw ApiException.field("categoryId", "INVALID_FORMAT", Lang.t("Danh mục tài liệu không tồn tại", "Unknown category"));
        }
        String hash = Ids.sha256(content);
        if (documents.findByContentHash(hash).isPresent()) {
            throw new ApiException(ErrorCode.CONFLICT, Lang.t("Tài liệu có nội dung trùng với tài liệu đã có", "Duplicate document content"));
        }
        RagDocument d = tx.execute(s -> {
            RagDocument doc = new RagDocument();
            doc.setTitle(title == null || title.isBlank() ? fileName.substring(0, fileName.lastIndexOf('.')) : title.trim());
            doc.setFileName(fileName);
            doc.setFileType(ext);
            doc.setSizeBytes(content.length);
            doc.setCategoryId(categoryId == null || categoryId.isBlank() ? null : categoryId);
            doc.setContentHash(hash);
            doc.setStatus("processing");
            doc.setStoragePath("pending");
            doc.setUploadedBy(adminId);
            doc.setUploadedAt(clock.instant());
            documents.save(doc);
            doc.setStoragePath(storage.save("rag", doc.getId() + "." + ext, content));
            return doc;
        });
        audit.info(adminId, "rag.document", "Tải lên tài liệu " + d.getTitle());
        executor.submit(() -> index(d.getId()));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", d.getId());
        out.put("title", d.getTitle());
        out.put("status", d.getStatus());
        out.put("chunkCount", 0);
        return out;
    }

    /** JOB-09: xử lý một tài liệu. */
    public void index(String documentId) {
        RagDocument d = documents.findById(documentId).orElse(null);
        if (d == null) {
            return;
        }
        try {
            byte[] content = storage.read(d.getStoragePath());
            List<TextSection> sections = extractor.extract(content, d.getFileName());
            List<TextSection> pieces = chunker.chunk(sections);
            if (pieces.isEmpty()) {
                throw new TextExtractor.ExtractionFailed();
            }
            if (!embeddings.embeddingAvailable()) {
                throw new AiException(AiException.Kind.NOT_CONFIGURED, "Chưa cấu hình model embedding (VILAO_API_KEY)");
            }
            List<float[]> vecs = new ArrayList<>();
            for (int i = 0; i < pieces.size(); i += EMBED_BATCH) {
                List<String> batch = pieces.subList(i, Math.min(pieces.size(), i + EMBED_BATCH)).stream()
                        .map(p -> (p.heading() == null ? "" : p.heading() + "\n") + p.text()).toList();
                vecs.addAll(embeddings.embed(batch));
            }
            String model = embeddings.modelName();
            tx.executeWithoutResult(s -> {
                vectors.deleteByDocument(documentId);
                chunks.deleteByDocument(documentId);
                chunks.flush();
                for (int i = 0; i < pieces.size(); i++) {
                    TextSection p = pieces.get(i);
                    RagChunk c = new RagChunk();
                    c.setDocumentId(documentId);
                    c.setChunkIndex(i);
                    c.setHeading(p.heading() == null ? null : Text.truncate(p.heading(), 500));
                    c.setPageNumber(p.pageNumber());
                    c.setContent(p.text());
                    c.setTokenCount(Math.max(1, p.text().length() / 4));
                    chunks.save(c);
                    chunks.flush();
                    vectors.save(c.getId(), model, vecs.get(i));
                }
                RagDocument doc = documents.findById(documentId).orElseThrow();
                doc.setStatus("indexed");
                doc.setChunkCount(pieces.size());
                doc.setErrorMessage(null);
                doc.setIndexedAt(clock.instant());
            });
            log.info("Đã index tài liệu {} ({} chunk)", d.getTitle(), pieces.size());
        } catch (Exception e) {
            String reason = e instanceof TextExtractor.ExtractionFailed ? e.getMessage()
                    : e instanceof ApiException a && a.code() == ErrorCode.UNSUPPORTED_MEDIA_TYPE ? "Định dạng tệp không được hỗ trợ"
                    : e instanceof AiException a ? (a.kind() == AiException.Kind.NOT_CONFIGURED ? "Chưa cấu hình model embedding (VILAO_API_KEY)"
                    : "Dịch vụ embedding lỗi, hãy thử index lại")
                    : "Lỗi xử lý: " + e.getClass().getSimpleName();
            log.warn("Index tài liệu {} thất bại: {}", documentId, reason);
            tx.executeWithoutResult(s -> documents.findById(documentId).ifPresent(doc -> {
                doc.setStatus("failed");
                doc.setChunkCount(0);
                doc.setErrorMessage(reason);
            }));
        }
    }

    // ---------- ADM-13 ----------
    @Transactional(readOnly = true)
    public Map<String, Object> detail(String id, Integer page, Integer pageSize) {
        RagDocument d = documents.findById(id).orElseThrow(ApiException::notFound);
        PageMeta.Req req = PageMeta.req(page, pageSize, 20);
        Page<RagChunk> p = chunks.findByDocumentIdOrderByChunkIndex(id, PageRequest.of(req.page() - 1, req.pageSize()));
        List<Map<String, Object>> list = new ArrayList<>();
        for (RagChunk c : p.getContent()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("index", c.getChunkIndex());
            m.put("heading", c.getHeading());
            m.put("pageNumber", c.getPageNumber());
            m.put("text", c.getContent());
            m.put("tokenCount", c.getTokenCount());
            list.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("document", view(d, catNames()));
        out.put("chunks", list);
        out.put("chunksMeta", PageMeta.meta(req, p.getTotalElements()));
        return out;
    }

    // ---------- ADM-14 ----------
    @Transactional
    public Map<String, Object> update(String adminId, String id, Map<String, Object> raw) {
        RagDocument d = documents.findById(id).orElseThrow(ApiException::notFound);
        Checks c = new Checks();
        Body b = new Body(raw, c);
        if (b.has("title")) {
            String t = b.str("title");
            if (c.required("title", t)) {
                c.maxLength("title", t, 300);
                d.setTitle(t);
            }
        }
        if (b.has("categoryId")) {
            String cat = b.str("categoryId");
            if (cat != null && !categories.existsById(cat)) {
                c.invalid("categoryId", "Danh mục không tồn tại", "Unknown category");
            } else {
                d.setCategoryId(cat);
            }
        }
        c.throwIfAny();
        audit.info(adminId, "rag.document", "Sửa tài liệu " + d.getTitle());
        return Map.of("document", view(d, catNames()));
    }

    // ---------- ADM-15 ----------
    public Map<String, Object> reindex(String adminId, String id) {
        RagDocument d = tx.execute(s -> {
            RagDocument doc = documents.findById(id).orElseThrow(ApiException::notFound);
            if ("processing".equals(doc.getStatus())) {
                throw new ApiException(ErrorCode.DOCUMENT_BUSY);
            }
            doc.setStatus("processing");
            doc.setErrorMessage(null);
            return doc;
        });
        audit.info(adminId, "rag.document", "Index lại tài liệu " + d.getTitle());
        executor.submit(() -> index(id));
        return Map.of("id", id, "status", "processing");
    }

    // ---------- ADM-16 ----------
    @Transactional
    public void delete(String adminId, String id) {
        RagDocument d = documents.findById(id).orElseThrow(ApiException::notFound);
        if ("processing".equals(d.getStatus())) {
            throw new ApiException(ErrorCode.DOCUMENT_BUSY);
        }
        vectors.deleteByDocument(id);
        chunks.deleteByDocument(id);
        documents.delete(d);
        storage.delete(d.getStoragePath());
        audit.info(adminId, "rag.document", "Xóa tài liệu " + d.getTitle());
    }

    // ---------- ADM-17 ----------
    public synchronized Map<String, Object> reindexAll(String adminId) {
        Map<String, Object> running = reindexJob.get();
        if (running != null && "running".equals(running.get("status"))) {
            return running;
        }
        List<String> ids = documents.findAll().stream().filter(d -> !"processing".equals(d.getStatus())).map(RagDocument::getId).toList();
        Map<String, Object> job = new java.util.concurrent.ConcurrentHashMap<>();
        job.put("jobId", "job_" + Ids.token(6));
        job.put("status", "running");
        job.put("total", ids.size());
        job.put("done", 0);
        reindexJob.set(job);
        tx.executeWithoutResult(s -> ids.forEach(id -> documents.findById(id).ifPresent(d -> d.setStatus("processing"))));
        audit.info(adminId, "rag.document", "Index lại toàn bộ kho tri thức (" + ids.size() + " tài liệu)");
        AtomicInteger done = new AtomicInteger();
        executor.submit(() -> {
            for (String id : ids) {
                index(id);
                job.put("done", done.incrementAndGet());
            }
            job.put("status", "done");
        });
        return new LinkedHashMap<>(job);
    }

    // ---------- ADM-18 ----------
    @Transactional(readOnly = true)
    public List<Map<String, Object>> categoriesList() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (RagCategory c : categories.findAllByOrderByCreatedAt()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.getId());
            m.put("name", c.getName());
            m.put("documentCount", documents.countByCategoryId(c.getId()));
            out.add(m);
        }
        return out;
    }

    // ---------- ADM-19 ----------
    @Transactional
    public Map<String, Object> createCategory(String adminId, Map<String, Object> raw) {
        String name = raw.get("name") == null ? null : raw.get("name").toString().trim();
        Checks c = new Checks();
        if (c.required("name", name)) {
            c.maxLength("name", name, 100);
        }
        c.throwIfAny();
        String key = Text.fold(name);
        if (categories.findByNameKey(key).isPresent()) {
            throw new ApiException(ErrorCode.CONFLICT, Lang.t("Danh mục đã tồn tại", "Category already exists"));
        }
        RagCategory rc = new RagCategory();
        rc.setName(name);
        rc.setNameKey(key);
        rc.setCreatedAt(clock.instant());
        categories.save(rc);
        audit.info(adminId, "rag.category", "Thêm danh mục tài liệu " + name);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", rc.getId());
        m.put("name", rc.getName());
        m.put("documentCount", 0);
        return m;
    }

    /** Dùng cho dữ liệu mẫu. */
    public RagCategory ensureCategory(String name) {
        return categories.findByNameKey(Text.fold(name)).orElseGet(() -> {
            RagCategory rc = new RagCategory();
            rc.setName(name);
            rc.setNameKey(Text.fold(name));
            rc.setCreatedAt(Instant.now(clock));
            return categories.save(rc);
        });
    }
}
