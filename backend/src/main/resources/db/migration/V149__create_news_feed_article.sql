-- 연합뉴스(재난안전데이터공유플랫폼 DSSP-IF-10747)에서 모아 둔 기사. specs/010-news-event-link research R11.
-- 키워드 검색이 없는 API 라 주기적으로 받아 두고 사건 화면에서 이 표를 거른다.
-- 본문은 저장하지 않는다(FR-003). 원문 링크는 API 가 주지 않아 컬럼이 없다.
CREATE TABLE news_feed_article (
    yna_no       BIGINT       PRIMARY KEY,
    title        VARCHAR(500) NOT NULL,
    published_at TIMESTAMP    NOT NULL
);

CREATE INDEX idx_news_feed_article_published_at ON news_feed_article (published_at);
