-- 옛 text-embedding-3-small 벡터 컬럼을 지운다(specs/015 P6). 인덱스 idx_disaster_alert_embedding_hnsw 는 컬럼과 함께 지워진다.
-- 지운 벡터는 DB 백업에서만 되살릴 수 있다.
ALTER TABLE disaster_alert DROP COLUMN embedding;
