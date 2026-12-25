-- 연합뉴스 RSS 에서 모아 둔 기사. specs/010-news-event-link research R12.
-- 피드가 최신 120건만 주므로 주기적으로 받아 두고 사건 화면에서 이 표를 거른다.
-- 본문은 저장하지 않는다(FR-003).
CREATE TABLE news_feed_article (
    url          VARCHAR(500) PRIMARY KEY,
    title        VARCHAR(500) NOT NULL,
    published_at TIMESTAMP    NOT NULL,
    image_url    VARCHAR(500) NULL
);

CREATE INDEX idx_news_feed_article_published_at ON news_feed_article (published_at);
