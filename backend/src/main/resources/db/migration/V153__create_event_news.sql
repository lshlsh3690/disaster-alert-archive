-- 사건 관련 뉴스 기사(specs/010-news-event-link, data-model.md)
--
-- 사건 번호(disaster_events.id)는 재클러스터링 백필 때 지우고 다시 매기므로 키로 쓰지 않는다.
-- 사건 영구 링크와 같은 대표 알림 sn(disaster_alert.sn)을 키로 쓴다(FR-005).
-- 외래 키는 두지 않는다: 대표 sn 은 알림 맥락의 값이고(헌법 VII), 재클러스터링으로 대표가 바뀐
-- 옛 행은 남아도 조회되지 않을 뿐이다.
--
-- event_news_search  : 사건당 1행. 마지막 검색 시도 시각·결과 상태, 기타 유형이면 LLM 이 뽑은 검색 핵심어.
--                      실패해도 searched_at 을 갱신해 요청마다 출처를 다시 부르지 않게 한다(FR-009).
-- event_news_article : 사건에 붙은 기사(최대 5건). 명세의 "뉴스 기사"와 "사건-기사 연결"을 한 표로 합쳤다 —
--                      같은 기사가 두 사건에 붙는 일이 드물어 기사 표를 따로 두면 조인만 는다.
--                      본문·요약 컬럼은 없다(FR-003). position 은 출처가 준 순서이며 화면에 보이지 않는다(FR-006).
CREATE TABLE event_news_search (
    representative_sn BIGINT       PRIMARY KEY,
    status            VARCHAR(16)  NOT NULL,
    keywords          VARCHAR(100) NULL,
    searched_at       TIMESTAMP    NOT NULL
);

CREATE TABLE event_news_article (
    id                BIGSERIAL     PRIMARY KEY,
    representative_sn BIGINT        NOT NULL,
    url               VARCHAR(1000) NOT NULL,
    title             VARCHAR(500)  NOT NULL,
    press             VARCHAR(100)  NULL,
    published_at      TIMESTAMP     NOT NULL,
    image_url         VARCHAR(500)  NULL,
    position          INT           NOT NULL,
    CONSTRAINT uk_event_news_article_sn_url UNIQUE (representative_sn, url)
);
