-- H2 (chạy thử không cần Docker): không có pgvector nên lưu vector dạng văn bản "[0.1,0.2,…]", tính cosine trong Java.
CREATE TABLE rag_chunk_embeddings (
    chunk_id    VARCHAR(36)  PRIMARY KEY REFERENCES rag_chunks (id) ON DELETE CASCADE,
    model       VARCHAR(100) NOT NULL,
    embedding   VARCHAR(1000000) NOT NULL
);
