-- Qwen3-Embedding-0.6B(1024차원) 벡터 컬럼. 옛 embedding 은 되돌리기용으로 남긴다.
-- 빈 채로 추가하고 채우기 스크립트가 채운다. 인덱스 설정은 idx_disaster_alert_embedding_hnsw 와 같다.
ALTER TABLE disaster_alert ADD COLUMN embedding_qwen3 vector(1024);

CREATE INDEX idx_disaster_alert_embedding_qwen3_hnsw
    ON disaster_alert USING hnsw (embedding_qwen3 vector_cosine_ops)
    WITH (m = 16, ef_construction = 64);
