# Data Model: 재난 사건 관련 뉴스 기사 연결

새 맥락 `domain/news`. 사건·알림은 사건 맥락(`domain/event`)과 알림 맥락(`domain/disasteralert`)의 service 를 거쳐 읽고, 저장은 대표 알림 sn(숫자)로만 참조한다(헌법 VII). 명세 엔티티 "뉴스 기사"와 "사건-기사 연결"은 한 표 `event_news_article` 로 합쳤다. 같은 기사가 여러 사건에 붙는 경우는 드물어 기사 표를 따로 두면 조인만 늘기 때문이다(헌법 I). 같은 기사가 두 사건에 붙으면 행이 두 개다.

## 표 (Flyway `V153__create_event_news.sql`)

### `event_news_search` — 사건 기사 검색 기록 (사건당 1행)

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| `representative_sn` | `bigint` | PK | 사건 대표 알림 sn. 사건 ID 가 아니다(백필 때 바뀜, FR-005) |
| `status` | `varchar(16)` | NOT NULL | `FOUND` / `NONE` / `FAILED` (아래 상태 전이) |
| `keywords` | `varchar(100)` | NULL | 기타 유형이면 LLM 이 뽑아 정리한 핵심어(줄바꿈 구분, 최대 2개, 하나당 40자 이내). 뽑았지만 없으면 빈 문자열(다시 뽑지 않음). 아직 안 뽑았거나 그 외 유형이면 NULL(유형 동의어는 코드 표) |
| `searched_at` | `timestamp` | NOT NULL | 마지막 시도 시각(한국 시간). 다시 찾을지 판정(R3)에 쓴다 |

### `event_news_article` — 사건에 붙은 기사

| 컬럼 | 타입 | 제약 | 설명 |
|---|---|---|---|
| `id` | `bigserial` | PK | |
| `representative_sn` | `bigint` | NOT NULL | 어느 사건의 기사인가 |
| `url` | `varchar(1000)` | NOT NULL | 출처가 준 링크(구글 경유 주소). 기사 식별 |
| `title` | `varchar(500)` | NOT NULL | " - 언론사" 꼬리를 뗀 제목(FR-012) |
| `press` | `varchar(100)` | NULL | 언론사 이름 |
| `published_at` | `timestamp` | NOT NULL | 발행 시각(한국 시간) |
| `position` | `int` | NOT NULL | 출처가 준 순서(0부터). 표시 순서에만 쓰고 화면에 보이지 않는다(FR-006) |

- `UNIQUE (representative_sn, url)` — 한 사건 안 중복 금지. 이 인덱스가 사건별 조회도 겸한다.
- 외래 키는 두지 않는다. 대표 sn 은 알림 맥락의 값이고(헌법 VII), 재클러스터링으로 대표가 바뀐 옛 행은 남아도 조회되지 않을 뿐이다.
- 본문·요약 컬럼은 없다(FR-003).

## 모아 둔 기사 (Flyway `V154__create_news_feed_article.sql`, 2026-11-30)

`news_feed_article` — `url varchar(500) PK`(기사 원문 주소), `title varchar(500)`, `published_at timestamp`, `image_url varchar(500)`(없으면 null). 본문은 없다.
`event_news_article.url` 에는 연합뉴스 원문 주소, `image_url` 에는 사진 주소가 들어간다(research R12).

## 엔티티 (`domain/news/model`)

- `EventNewsSearch` (`@Entity`, `event_news_search`): 상태 변경은 엔티티 메서드로만 — `recordFound(now)`, `recordNone(now)`, `recordFailed(now)`, `rememberKeywords(list)`.
- `EventNewsArticle` (`@Entity`, `event_news_article`): 생성 후 바뀌지 않는다. 목록 교체는 삭제 후 삽입.

## 상태 전이 (`event_news_search.status`)

```text
(없음) ──검색 성공, 남은 기사 ≥1──▶ FOUND
(없음) ──검색 성공, 남은 기사 0 / 핵심어 없음──▶ NONE
(없음) ──출처 실패·거부·핵심어 추출 실패──▶ FAILED

FOUND ──(진행 중, 6h 경과) 재검색, 남은 기사 ≥1──▶ FOUND (목록 교체)
FOUND ──(진행 중, 6h 경과) 재검색, 남은 기사 0──▶ FOUND (기존 목록 유지, searched_at 만 갱신)
FOUND ──재검색 실패──▶ FOUND (기존 목록 유지, searched_at 갱신 — 실패로 목록을 지우지 않는다)
NONE  ──(진행 중, 6h 경과) 재검색──▶ FOUND / NONE
FAILED ──6h 경과 후 재시도──▶ FOUND / NONE / FAILED
```

`searched_at` 은 실패해도 갱신한다. 그래야 실패한 사건이 요청마다 다시 출처를 부르지 않는다(FR-009).

## 순수 규칙 클래스 (`domain/news/model`, JPA·Spring import 금지, 헌법 VI)

| 클래스 | 입력 | 출력 / 규칙 | 근거 |
|---|---|---|---|
| `NewsRegionName` | 대표 지역명 문자열 | 검색 이름 1개 + 제목 대조 별칭 목록. 시군구 있으면 시군구(끝 시·군·구 뗀 형태 포함), 없으면 시도와 약칭 | FR-003a, R5 |
| `NewsTypeKeywords` | 재난 유형 | 동의어 목록(표에 없으면 유형 이름 하나) | FR-003a, R5 |
| `NewsKeywordSanitizer` | LLM 핵심어 목록, 지역 별칭 | 최대 2개, 일반어·지역명·"OOO씨" 제거 | FR-004a, FR-011, R6 |
| `NewsPeriod` | 첫·마지막 알림 시각, 여유 일수 | `includes(publishedAt)` — 첫 알림 일자 00:00 ~ 마지막 알림 + 3일 | FR-004 |
| `NewsTitleFilter` | 별칭, 핵심어, 기간 | 제목에 별칭 ≥1 그리고 핵심어 ≥1, 기간 안, 링크 중복 제거, 최대 5건 | FR-001, FR-003a |
| `NewsRefreshPolicy` | 검색 기록(상태·시각) 또는 없음, 진행 여부, 현재 시각, 갱신 주기 | 다시 찾을지 | FR-008, R3 |
| `NewsSearchQuery` | 검색 이름, 핵심어, 기간 | 출처 무관 검색 조건(값 객체). 구글 문자열 조립은 출처 구현이 한다 | FR-010 |
| `GoogleNewsRssParser` | RSS XML 문자열 | 기사 목록(제목 꼬리 제거, 시각 KST 변환) | FR-012, R4 |
| `NewsSearchThrottle` | 시계, 최소 간격, 대기 상한, 중지 시간 | 차례 예약(바로/대기 ms/불가), 거부 시 중지 | FR-009, R2 |

`GoogleNewsRssParser` 는 출처 구현 패키지(`domain/news/source`)에 두지만 JDK 만 쓰는 순수 클래스다.

## 다른 맥락에서 받는 값

- 알림 맥락 `DisasterAlertQueryService.findAlertSummary(sn)` → `AlertSummary`(eventId, representativeSn). 기존 메서드 재사용.
- 사건 맥락 `EventQueryService` 에 새 조회 메서드 `newsSubject(eventId)` → `EventNewsSubject`(재난 유형, 대표 지역명, 첫·마지막 알림 시각, 진행 여부, 서로 다른 문자 본문 앞 몇 건). 진행 여부는 사건 상세와 같은 계산을 쓴다. 번역은 하지 않는다.
