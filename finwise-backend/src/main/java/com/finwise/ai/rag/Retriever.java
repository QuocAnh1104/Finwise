package com.finwise.ai.rag;

import com.finwise.ai.AiException;
import com.finwise.ai.client.EmbeddingClient;
import com.finwise.entity.RagCategory;
import com.finwise.entity.RagChunk;
import com.finwise.entity.RagDocument;
import com.finwise.repo.RagCategoryRepo;
import com.finwise.repo.RagChunkRepo;
import com.finwise.repo.RagDocumentRepo;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * RagRetriever (M7, port từ repo AI): embed câu hỏi → tìm top_k trong tài liệu đã index → bỏ đoạn dưới ngưỡng
 * confidence → giữ tối đa top_n. Không có đoạn đạt ngưỡng → {@code sufficient=false} (chatbot trả "chưa đủ thông tin").
 */
@Component
public class Retriever {

    private final EmbeddingClient embeddingClient;
    private final QueryEmbeddings queryEmbeddings;
    private final VectorStore store;
    private final RagChunkRepo chunks;
    private final RagDocumentRepo documents;
    private final RagCategoryRepo categories;

    public Retriever(EmbeddingClient embeddingClient, QueryEmbeddings queryEmbeddings, VectorStore store, RagChunkRepo chunks,
                     RagDocumentRepo documents, RagCategoryRepo categories) {
        this.embeddingClient = embeddingClient;
        this.queryEmbeddings = queryEmbeddings;
        this.store = store;
        this.chunks = chunks;
        this.documents = documents;
        this.categories = categories;
    }

    public record RetrievedChunk(String chunkId, String documentId, String title, String category, String heading,
                                 Integer pageNumber, String content, double score) {
    }

    public record Result(String question, List<RetrievedChunk> chunks, List<RetrievedChunk> candidates,
                         boolean sufficient, double threshold) {
    }

    public boolean available() {
        return embeddingClient.embeddingAvailable();
    }

    public Result retrieve(String question, int topK, int topN, double threshold) {
        if (!embeddingClient.embeddingAvailable()) {
            throw new AiException(AiException.Kind.NOT_CONFIGURED, "Chưa cấu hình model embedding cho RAG");
        }
        float[] query = queryEmbeddings.get(question);
        List<VectorStore.Scored> scored = store.search(query, embeddingClient.modelName(), topK);
        Map<String, RagChunk> byId = chunks.findByIdIn(scored.stream().map(VectorStore.Scored::chunkId).toList()).stream()
                .collect(Collectors.toMap(RagChunk::getId, Function.identity()));
        Map<String, RagDocument> docs = documents.findAllById(byId.values().stream().map(RagChunk::getDocumentId).distinct().toList())
                .stream().collect(Collectors.toMap(RagDocument::getId, Function.identity()));
        Map<String, String> catNames = categories.findAll().stream().collect(Collectors.toMap(RagCategory::getId, RagCategory::getName));
        List<RetrievedChunk> candidates = scored.stream()
                .filter(s -> byId.containsKey(s.chunkId()) && docs.containsKey(byId.get(s.chunkId()).getDocumentId()))
                .map(s -> {
                    RagChunk c = byId.get(s.chunkId());
                    RagDocument d = docs.get(c.getDocumentId());
                    return new RetrievedChunk(c.getId(), d.getId(), d.getTitle(), catNames.getOrDefault(d.getCategoryId(), null),
                            c.getHeading(), c.getPageNumber(), c.getContent(), Math.round(s.score() * 10000) / 10000.0);
                })
                .toList();
        // Chỉ đưa vào prompt các đoạn đạt ngưỡng: đoạn điểm thấp là nhiễu, dễ khiến LLM trích dẫn sai
        List<RetrievedChunk> top = candidates.stream().filter(c -> c.score() >= threshold).limit(topN).toList();
        return new Result(question, top, candidates, !top.isEmpty(), threshold);
    }
}
