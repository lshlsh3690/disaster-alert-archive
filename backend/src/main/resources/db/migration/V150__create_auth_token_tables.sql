-- Redis 에 있던 인증 상태를 Postgres 로 옮긴다. 토큰은 SHA-256 해시(64자)로만 저장한다.
-- 이메일당 Refresh Token 은 하나라 email 이 PK 다(로그인·재발급이 덮어쓴다).
CREATE TABLE refresh_token (
    email      VARCHAR(255) PRIMARY KEY,
    token_hash VARCHAR(64)  NOT NULL,
    expires_at TIMESTAMP    NOT NULL
);

CREATE TABLE token_blacklist (
    token_hash VARCHAR(64) PRIMARY KEY,
    expires_at TIMESTAMP   NOT NULL
);

-- 하루 한 번 만료 행을 지우는 쿼리(expires_at <= now)용
CREATE INDEX idx_refresh_token_expires_at ON refresh_token (expires_at);
CREATE INDEX idx_token_blacklist_expires_at ON token_blacklist (expires_at);
