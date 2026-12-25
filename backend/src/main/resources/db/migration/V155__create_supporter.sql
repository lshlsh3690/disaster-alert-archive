-- Buy Me a Coffee 웹훅으로 받은 후원. 공개 목록에 필요한 값만 둔다(이메일·금액·메시지는 저장하지 않는다).
CREATE TABLE supporter (
    payment_id   BIGINT       PRIMARY KEY,
    name         VARCHAR(100),
    supported_at TIMESTAMPTZ  NOT NULL,
    hidden       BOOLEAN      NOT NULL,
    refunded     BOOLEAN      NOT NULL
);
