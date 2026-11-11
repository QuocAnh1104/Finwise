-- PostgreSQL + pgvector: vector embedding của chunk tài liệu RAG.
-- Không cố định số chiều để đổi được model embedding; kho nhỏ nên tìm kiếm chính xác (quét toàn bộ).
CREATE EXTENSION IF NOT EXISTS vector;
CREATE TABLE rag_chunk_embeddings (
    chunk_id    VARCHAR(36)  PRIMARY KEY REFERENCES rag_chunks (id) ON DELETE CASCADE,
    model       VARCHAR(100) NOT NULL,
    embedding   vector       NOT NULL
);
