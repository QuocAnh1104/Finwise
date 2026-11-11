package com.finwise.ai.rag;

import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Lưu và tìm vector của chunk RAG (port từ ChunkEmbeddingDaoImpl của repo AI, chuyển sang JdbcTemplate).
 * PostgreSQL: pgvector, toán tử {@code <=>} (khoảng cách cosine). H2: vector dạng văn bản, tính cosine trong Java.
 */
@Component
public class VectorStore {

    public record Scored(String chunkId, double score) {
    }

    private final JdbcTemplate jdbc;
    private volatile Boolean postgres;

    public VectorStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private boolean isPostgres() {
        if (postgres == null) {
            postgres = Boolean.TRUE.equals(jdbc.execute((ConnectionCallback<Boolean>) c ->
                    c.getMetaData().getDatabaseProductName().toLowerCase().contains("postgres")));
        }
        return postgres;
    }

    public void save(String chunkId, String model, float[] embedding) {
        jdbc.update("delete from rag_chunk_embeddings where chunk_id = ?", chunkId);
        String value = isPostgres() ? "cast(? as vector)" : "?";
        jdbc.update("insert into rag_chunk_embeddings (chunk_id, model, embedding) values (?, ?, " + value + ")",
                chunkId, model, toLiteral(embedding));
    }

    public void deleteByDocument(String documentId) {
        jdbc.update("delete from rag_chunk_embeddings where chunk_id in (select id from rag_chunks where document_id = ?)", documentId);
    }

    /** top-k đoạn giống nhất trong các tài liệu đã index, cùng model embedding. */
    public List<Scored> search(float[] query, String model, int limit) {
        return isPostgres() ? searchPostgres(query, model, limit) : searchInMemory(query, model, limit);
    }

    private List<Scored> searchPostgres(float[] query, String model, int limit) {
        String q = toLiteral(query);
        return jdbc.query("""
                        select e.chunk_id, 1 - (e.embedding <=> cast(? as vector)) as score
                        from rag_chunk_embeddings e
                        join rag_chunks c on c.id = e.chunk_id
                        join rag_documents d on d.id = c.document_id
                        where d.status = 'indexed' and e.model = ?
                        order by e.embedding <=> cast(? as vector)
                        limit ?
                        """, (rs, i) -> new Scored(rs.getString(1), rs.getDouble(2)), q, model, q, limit);
    }

    private List<Scored> searchInMemory(float[] query, String model, int limit) {
        List<Scored> scored = new ArrayList<>();
        jdbc.query("""
                        select e.chunk_id, e.embedding
                        from rag_chunk_embeddings e
                        join rag_chunks c on c.id = e.chunk_id
                        join rag_documents d on d.id = c.document_id
                        where d.status = 'indexed' and e.model = ?
                        """, rs -> {
            scored.add(new Scored(rs.getString(1), cosine(query, parse(rs.getString(2)))));
        }, model);
        scored.sort(Comparator.comparingDouble(Scored::score).reversed());
        return scored.subList(0, Math.min(limit, scored.size()));
    }

    static String toLiteral(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 10).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }

    static float[] parse(String literal) {
        String body = literal.substring(1, literal.length() - 1);
        if (body.isBlank()) {
            return new float[0];
        }
        String[] parts = body.split(",");
        float[] v = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            v[i] = Float.parseFloat(parts[i].trim());
        }
        return v;
    }

    static double cosine(float[] a, float[] b) {
        if (a.length != b.length || a.length == 0) {
            return 0;
        }
        double dot = 0;
        double na = 0;
        double nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0 : dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
