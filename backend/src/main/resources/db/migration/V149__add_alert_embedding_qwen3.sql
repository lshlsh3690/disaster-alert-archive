-- Qwen3-Embedding-0.6B(1024차원) 벡터 컬럼. 옛 embedding 은 되돌리기용으로 남긴다.
-- 빈 채로 추가하고 채우기 스크립트가 채운다. 인덱스는 만들지 않는다 — 후보를 먼저 좁혀 재는 쿼리라 HNSW 가 쓰이지 않는다(docs/runbooks/hnsw-study.md).
ALTER TABLE disaster_alert ADD COLUMN embedding_qwen3 vector(1024);
