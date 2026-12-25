# 작업 목록: 재난 사건 관련 뉴스 기사 연결

**입력**: `specs/010-news-event-link/` 의 [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md), [data-model.md](data-model.md), [contracts/news-api.md](contracts/news-api.md), [quickstart.md](quickstart.md)

> **지난 작업 기록이다. 그대로 실행하지 않는다.** 출처(Google RSS → 연합뉴스 RSS, research R12)와 진행 규칙(RED 승인 게이트, 자동 커밋)은 이후 바뀌었다.

**작업 위치**: worktree `C:/tmp/wt-news-crawling`, 브랜치 `feature/news-crawling`. 메인 체크아웃이 아니다.

## 진행 규칙 (CLAUDE.md, 모든 단계에 적용)

- **Red → 사용자 확인 → Green**
  - 테스트 작업은 `tdd-developer` 를 `단계: RED` 로 호출한다. RED 결과는 그 agent 가 바로 커밋한다(상설 승인).
  - RED 가 끝나면 **멈추고**, 사용자에게 실행 방법(`./gradlew test --tests "<클래스>"` 또는 IntelliJ "JAR 매니페스트 사용")을 알린다.
  - 사용자가 "Green 진행"이라고 말한 뒤에만 `단계: GREEN`(+"사용자가 Red 를 확인했다")으로 다시 호출한다.
  - 프론트엔드도 같은 규칙이다.
- **Red 의 조건**
  - 컴파일되고 실행되어 단언에서 실패해야 한다.
  - 새 클래스는 RED 에서 로직 없는 뼈대(틀린 기본값 반환)를 `src/main` 에 함께 둔다.
  - 핵심 동작만 클래스당 2~4개 테스트한다. 경계값 테스트는 쓰지 않는다.
- **Green 뒤 리뷰**: 로직이 바뀌고 변경이 약 100줄 이상이면 `code-reviewer` 를 돌린다. 프롬프트에 `git diff` 를 직접 넣는다.
- **커밋**
  - RED 외의 커밋은 사용자가 요청할 때만 `commit-message` 스킬로 한다.
  - 아래 "커밋 지점"마다 나눈다. 커밋 뒤 푸시는 하지 않는다.
- **유료 호출**: LLM 실호출(로컬에서 기타 사건 열기 포함)은 사용자의 명시적 "진행해" 뒤에만 한다.

## 형식: `[ID] [P?] [Story] 설명`

- **[P]**: 병렬 실행 가능(다른 파일, 미완료 작업에 의존하지 않음)
- **[Story]**: US1(관련 기사 보기, P1) / US2(자동 검색 결과 안내, P2) / US3(진행 중 사건 갱신, P3)

경로 접두어:
- `B/` = `backend/src/main/java/com/disaster/alert/alertapi/`
- `BT/` = `backend/src/test/java/com/disaster/alert/alertapi/`
- `R/` = `backend/src/main/resources/`
- `F/` = `frontend/src/`

---

## Phase 1: 설정

**목적**: 설정 값과 끄기 스위치 (research R9)

- [ ] T001 `R/application.yml` 에 `news:` 블록을 추가한다: `enabled: ${NEWS_ENABLED:true}`, `refresh-hours: 6`, `grace-days: 3`, `max-articles: 5`, `min-interval-ms: 2000`, `max-wait-ms: 5000`, `refusal-pause-minutes: 30`. 값마다 이유를 한국어 주석으로 단다(research R2·R9).
- [ ] T002 [P] `B/domain/news/config/NewsProperties.java` 에 `@ConfigurationProperties("news")` record 를 만들고 등록한다(`@ConfigurationPropertiesScan` 또는 `@EnableConfigurationProperties` — 기존 설정 방식 확인 후 맞춘다).
- [ ] T003 [P] 루트 `.env.example` 에 `NEWS_ENABLED=true` 와 한 줄 설명을 추가한다(CLAUDE.md: 템플릿은 `application.yml` 의 `${...}` 참조와 1:1). 운영 `.env` 는 건드리지 않는다.

**커밋 지점 ①**: `chore(news): 기사 기능 설정과 끄기 스위치 추가`

---

## Phase 2: 기반 작업 (모든 스토리의 선행 조건)

**목적**: 저장 구조, 다른 맥락에서 받을 값, 출처 포트

- [ ] T004 `R/db/migration/V153__create_event_news.sql` 을 만든다. 표 `event_news_search`·`event_news_article` 을 [data-model.md](data-model.md) 표 정의대로 만들고, `UNIQUE (representative_sn, url)` 를 둔다. 외래 키는 두지 않는다. 만들기 직전에 `origin/develop` 에 V153 이 생기지 않았는지 다시 확인한다.
- [ ] T005 [P] `B/domain/news/model/EventNewsSearch.java` — `@Entity`. 상태 변경 메서드는 `recordFound(now)`, `recordNone(now)`, `recordFailed(now)`, `rememberKeywords(List<String>)` 다. setter 는 두지 않는다. 상태는 enum `NewsSearchStatus { FOUND, NONE, FAILED }`(`B/domain/news/model/NewsSearchStatus.java`)이고 `@Enumerated(STRING)` 으로 저장한다.
- [ ] T006 [P] `B/domain/news/model/EventNewsArticle.java` — `@Entity`, 정적 생성 메서드만 두고 생성 후 바뀌지 않는다.
- [ ] T007 `B/domain/news/repository/EventNewsSearchRepository.java`, `EventNewsArticleRepository.java` 를 만든다. 사건별 조회는 `position` 순, 사건별 삭제도 둔다.
- [ ] T008 [P] `B/domain/event/dto/EventNewsSubject.java` record 를 만든다: `primaryDisasterType`, `primaryRegionName`, `firstAlertAt`, `lastAlertAt`, `active`, `messages`(서로 다른 본문, 발령순).
- [ ] T009 `B/domain/event/service/EventQueryService.java` 에 `newsSubject(Long eventId)` 를 추가한다. 진행 여부는 상세 응답(`EventDetailResponse.of`)과 같은 계산을 재사용하고, 번역은 하지 않는다. 타임라인은 기존 `findTimelineRows` 를 쓴다. 없는 사건이면 `EVENT_NOT_FOUND`.
- [ ] T010 [P] 출처 포트와 값 객체를 만든다(헌법 VI 예외, research R4).
  - `B/domain/news/source/NewsSource.java`: `List<NewsItem> search(NewsSearchQuery)`, 출처 식별자 `String id()`
  - `B/domain/news/source/NewsSourceException.java`: 실패와 거부를 구분하는 플래그를 둔다
  - `B/domain/news/model/NewsItem.java`: record — title, press, url, publishedAt
  - `B/domain/news/model/NewsSearchQuery.java`: record — 지역 검색 이름, 핵심어 목록, 기간

**체크포인트**: `./gradlew compileJava` 통과. 로컬 DB 로 앱을 띄우면 V153 이 적용된다.

**커밋 지점 ②**: `feat(news): 사건 기사 저장 표와 출처 포트 추가`

---

## Phase 3: 사용자 스토리 1 — 사건 화면에서 관련 기사 보기 (P1) 🎯 MVP

**목표**: 사건 상세 아래에 관련 기사가 최대 5건 보이고, 영구 링크로 열어도 같은 목록이 보인다. 실종자 사건은 영역이 없다.

**독립 테스트**: 종료된 폭염 사건을 열면 기사가 보이고, 두 번째로 열 때는 출처를 다시 부르지 않는다(quickstart 2).

### Red A — 매칭 규칙 (순수 클래스)

- [ ] T011 [US1] `tdd-developer` **단계: RED** 를 호출한다. 테스트는 아래 3개 클래스이고, 뼈대는 `B/domain/news/model/` 에 둔다.
  - `BT/domain/news/model/NewsRegionNameTest.java`: 시군구가 있는 지역은 시군구 이름으로 검색하고 "청도군"·"청도" 둘 다 대조한다 / 시도만 있는 지역은 약칭("경북")을 쓴다
  - `BT/domain/news/model/NewsTypeKeywordsTest.java`: 폭염은 폭염·열사병·온열 / 표에 없는 유형은 유형 이름 하나
  - `BT/domain/news/model/NewsTitleFilterTest.java`: 제목에 지역명만 있고 핵심어가 없으면 버린다 / 둘 다 있으면 남긴다 / 사건 기간(첫 알림 일자 ~ 마지막 + 3일) 밖 발행은 버린다 / 같은 링크는 한 번만, 최대 5건
  - `NewsPeriod` 는 `NewsTitleFilter` 테스트로 함께 검증한다(별도 테스트 클래스 없음)
- [ ] T012 [US1] **멈춤** — 사용자가 Red A 를 확인하면 `tdd-developer` **단계: GREEN** 으로 구현한다. 동의어 표는 research R5 의 시작값을 쓰고, "불"은 넣지 않는다.

### Red B — 핵심어 정리·RSS 파싱·다시 찾기 판정·간격 제한 (순수 클래스)

- [ ] T013 [US1] `tdd-developer` **단계: RED** 를 호출한다.
  - `BT/domain/news/model/NewsKeywordSanitizerTest.java`: "OOO씨" 형태와 지역명·일반어를 뺀다 / 3개 이상이면 2개만 남긴다
  - `BT/domain/news/source/GoogleNewsRssParserTest.java`: 고정 XML 픽스처(`BT/../resources/news/google-news-sample.xml`, 실측 응답에서 기사 2~3건만 잘라 둔다)에서 제목 끝 " - 언론사" 를 떼고 언론사를 따로 읽는다 / GMT 발행 시각을 한국 시간으로 바꾼다
  - `BT/domain/news/model/NewsRefreshPolicyTest.java`(US1 범위만): 검색 기록이 없으면 찾는다 / 종료된 사건이고 마지막 검색이 성공이면 찾지 않는다
  - `BT/domain/news/model/NewsSearchThrottleTest.java`: 간격 안의 두 번째 요청은 남은 시간만큼 기다리라고 답한다 / 거부를 기록하면 중지 시간 동안 "불가"
- [ ] T014 [US1] **멈춤** — 사용자 확인 뒤 **GREEN**. 시계는 `java.time.Clock` 을 생성자로 받는다(순수 클래스 유지). 파서는 외부 엔티티를 끈 `DocumentBuilderFactory` 를 쓴다.

**커밋 지점 ③**: GREEN A·B 구현 — `feat(news): 기사 매칭·파싱·호출 간격 규칙 구현`. 사용자 요청 시 한다.

### 출처·추출기 구현 (외부 호출 — 단위 테스트 대신 quickstart 수동 확인)

- [ ] T015 [P] [US1] `B/domain/news/source/GoogleNewsRssSource.java` 를 만든다.
  - 전용 `RestClient`(연결 3초, 읽기 5초), `User-Agent` 는 일반 이름
  - 검색어는 `{지역} ({k1} OR {k2}) after:{첫 알림 전날} before:{마지막 + 4일}`, `hl=ko&gl=KR&ceid=KR:ko`(research R4)
  - 429·503·RSS 아닌 응답은 거부, 그 밖의 실패는 실패로 `NewsSourceException` 을 던진다
- [ ] T016 [P] [US1] `B/domain/news/service/NewsKeywordExtractor.java` 를 만든다.
  - 공용 `ChatModel`, gpt-4o-mini, temperature 0, JSON 응답
  - 프롬프트는 research R6(실측 `kw.js` 와 같은 규칙)을 클래스 상수로 두고, 입력은 본문 앞 3건
  - 결과는 `NewsKeywordSanitizer` 로 정리한다. 실패하면 빈 Optional 을 돌려주고 `warn` 로그를 남긴다

### Red C — 조율 서비스 (통합)

- [ ] T017 [US1] `tdd-developer` **단계: RED** 를 호출한다. 테스트는 `BT/domain/news/service/EventNewsServiceIntegrationTest.java`(`@IntegrationTest`)이다. `NewsSource`·`NewsKeywordExtractor` 는 가짜 빈(`@MockitoBean` 또는 테스트 설정)으로 바꿔 외부 호출이 없게 한다. 핵심 동작:
  - 처음 요청은 출처를 한 번 부르고 남은 기사를 저장해 `FOUND` 로 돌려준다 / 같은 종료 사건의 두 번째 요청은 출처를 부르지 않는다
  - 실종자 사건(본문에 "OOO씨"+나이)은 `HIDDEN` 이고 출처·추출기 호출이 0회다
  - 기타 유형 사건은 추출기가 준 핵심어로 검색하고, 핵심어를 검색 기록에 저장한다
  - 뼈대: `B/domain/news/service/EventNewsService.java`(빈 응답 반환), `B/domain/news/dto/EventNewsResponse.java`(contracts 필드, 기사 목록은 중첩 record)
- [ ] T018 [US1] **멈춤** — 사용자 확인 뒤 **GREEN**. 구현 내용:
  - sn 해석은 `DisasterAlertQueryService.findAlertSummary`(`AlertSummary`) 로 한다. 묶이지 않은 알림은 `HIDDEN`, 없는 sn 은 `DISASTER_ALERT_NOT_FOUND`
  - 사건 정보는 `EventQueryService.newsSubject` 로 읽는다
  - `NewsRefreshPolicy` 판정 → `TranslationRequestCoalescer` 로 사건별 병합 → `NewsSearchThrottle` 차례 예약 순서로 진행한다. 차례가 5초를 넘으면 저장 목록만 돌려준다(없으면 `UNAVAILABLE`)
  - 검색 → `NewsTitleFilter` → 저장. 외부 호출 구간은 트랜잭션 밖에 두고, 저장만 짧은 트랜잭션으로 한다
  - `news.enabled=false` 면 `HIDDEN`
  - 연속 실패가 20회를 넘으면 `error` 를 1회 남기고, 그 전까지는 `warn` 이다(research R10)
- [ ] T019 [US1] `B/domain/news/controller/NewsController.java` 에 `GET /api/v1/news/events/{sn}` → `ApiResponse<EventNewsResponse>` 를 만든다. 공개 엔드포인트이므로 `SecurityConfig` 의 permitAll 목록에 `/api/v1/news/**` 가 필요한지 확인하고 맞춘다.
- [ ] T020 [US1] `code-reviewer` 를 호출한다. Phase 2~3 백엔드 `git diff` 와 변경 파일·줄 범위를 프롬프트에 넣는다(약 100줄 이상, 로직·마이그레이션 변경). 결과를 사용자에게 보고한다.

**커밋 지점 ④**: `feat(news): 사건 관련 기사 조회 API 추가` (출처·추출기·서비스·컨트롤러). 사용자 요청 시 한다.

### Red D — 프론트엔드

- [ ] T021 [US1] `tdd-developer` **단계: RED**(프론트엔드)를 호출한다. 테스트는 `F/api/newsApi.test.ts`(기존 `alertApi.test.ts` 처럼 axios 를 목킹한다):
  - `FOUND` 응답을 `ZEventNews` 로 파싱해 기사 목록을 돌려준다
  - `HIDDEN` 응답은 `articles` 가 빈 배열이고 `source` 가 null 이어도 파싱된다
  - 뼈대: `F/types/news.ts`(스키마), `F/api/newsApi.ts`(빈 값 반환)
- [ ] T022 [US1] **멈춤** — 사용자 확인 뒤 **GREEN**. 구현 내용:
  - `F/api/newsApi.ts`: `X-Auth-Required: false`
  - `F/lib/queries/useEventNews.ts`: 키 `["eventNews", sn]`, `retry: false`, `staleTime` 5분, `enabled: sn != null`
  - `F/components/EventNewsSection.tsx`: 제목(새 탭, `rel="noopener noreferrer"`), 언론사, 발행 시각(분 단위). 로딩·`NONE`·`UNAVAILABLE` 은 안내 문구로 보인다
  - `F/app/events/[id]/EventDetailClient.tsx`: 1157px 이상은 본문 오른쪽에 기사 칸(그리드·sticky), 그보다 좁으면 타임라인 `section` 바로 아래에 둔다. `HIDDEN` 이면 칸을 두지 않는다(research R8, 2026-11-29 사용자 결정). 제목 카드·타임라인 마크업은 바꾸지 않는다
  - `F/constants/i18n.ts`: `news.title`·`news.empty`·`news.unavailable`·`news.loading` 을 ko/en/ja/zh 로
- [ ] T023 [US1] `ui-checker` 로 사건 상세의 모바일·데스크톱 폭을 확인한다(기사 있는 사건, 없는 사건, 실종자 사건).

**커밋 지점 ⑤**: `feat(news): 사건 상세에 관련 기사 영역 추가`. 사용자 요청 시 한다.

**체크포인트**: US1 단독으로 동작한다. quickstart 2·4 를 확인한다(기타 사건을 여는 것은 LLM 비용 — 사용자 승인 후).

---

## Phase 4: 사용자 스토리 2 — 자동 검색 결과임을 알 수 있다 (P2)

**목표**: 기사 영역에 출처 표기와 "자동으로 찾은 기사이며 관련 없는 기사가 섞일 수 있다" 안내가 있다. 점수·순위 번호는 없다(FR-006).

**독립 테스트**: 기사 영역에 출처 문구와 안내 문구가 보이고, 숫자 순위가 없다.

- [ ] T024 [US2] `F/components/EventNewsSection.tsx` 에 출처 표기와 자동 검색 안내 문구를 추가한다. 출처 표기는 `source` 값으로 고른다(`GOOGLE_NEWS` → `news.sourceGoogle`). 목록에 번호 매김(`<ol>` 번호 등)이 보이지 않게 한다.
- [ ] T025 [P] [US2] `F/constants/i18n.ts` 에 `news.disclaimer`·`news.sourceGoogle` 를 ko/en/ja/zh 로 추가한다.

이 스토리는 문구 추가뿐이라 별도 Red 를 두지 않는다. 계약 필드(`source`)는 Red D 에서 이미 검증한다.

**커밋 지점 ⑥**: `feat(news): 기사 영역에 출처와 자동 검색 안내 표시`. 사용자 요청 시 한다.

---

## Phase 5: 사용자 스토리 3 — 진행 중 사건의 새 기사 반영 (P3)

**목표**: 진행 중 사건은 6시간마다 다시 찾고, 실패나 빈 결과로 기존 목록을 잃지 않는다.

**독립 테스트**: 진행 중 사건의 검색 기록 시각을 6시간 전으로 바꾸고 다시 열면 출처를 다시 부른다(quickstart 2).

### Red E

- [ ] T026 [US3] `tdd-developer` **단계: RED** 를 호출한다.
  - `BT/domain/news/model/NewsRefreshPolicyTest.java` 에 추가: 진행 중 사건은 마지막 검색 후 6시간이 지나면 찾는다 / 실패한 검색은 진행 여부와 상관없이 6시간 뒤 다시 찾는다
  - `EventNewsServiceIntegrationTest` 에 추가: 진행 중 사건의 재검색이 실패하거나 0건이면 기존 기사 목록이 그대로 남는다 / 재검색이 1건 이상이면 목록이 새 결과로 바뀐다
- [ ] T027 [US3] **멈춤** — 사용자 확인 뒤 **GREEN**. `NewsRefreshPolicy` 를 확장하고, `EventNewsService` 저장 단계에 data-model 상태 전이(FOUND 유지 규칙)를 반영한다.

**커밋 지점 ⑦**: `feat(news): 진행 중 사건 기사 6시간 주기 갱신`. 사용자 요청 시 한다.

---

## Phase 6: 마무리

- [ ] T028 [P] `CLAUDE.md` 아키텍처 절에 `domain/news` 를 한 단락으로 추가한다. 내용은 출처(구글 뉴스 RSS, 비공식), 동기 검색 + 간격 제한, 기타 유형 LLM 핵심어, 실종자 제외, `NEWS_ENABLED`, `specs/010-news-event-link/` 링크다. 도메인 목록에 `news` 를 넣는다.
- [ ] T029 [P] `B/domain/archive/service/ArchiveService.java` javadoc 의 "뉴스 기사를 사건에 연결할 때도 이 키를 쓴다(로드맵)" 를 실제 구현 위치를 가리키도록 고친다.
- [ ] T030 quickstart 1·2·4·5 를 실행하고 결과를 "N건 중 M건" 형식으로 사용자에게 보고한다. 기타 사건 LLM 호출은 승인 후에만 한다.
- [ ] T031 `docs-drift` 로 `CLAUDE.md` 의 새 단락과 `specs/010-news-event-link/plan.md` 가 코드와 맞는지 확인한다(문서가 바뀌었으므로).
- [ ] T032 PR 은 사용자 요청 시 `pr-message` 스킬로, base `develop` 로 만든다. 운영 반영 뒤 SC-001·SC-002 실측(quickstart 3)은 별도로 진행한다.

**커밋 지점 ⑧**: `docs(news): 기사 연결 기능 문서 반영`. 사용자 요청 시 한다.

---

## 의존 관계

```text
Phase 1 설정 ─▶ Phase 2 기반 ─▶ US1 (Red A → Red B → 출처·추출기 → Red C → API → Red D → 화면)
                                   │
                                   ├─▶ US2 (US1 의 EventNewsSection 위에 문구만)
                                   └─▶ US3 (US1 의 NewsRefreshPolicy·EventNewsService 확장)
US1·US2·US3 ─▶ Phase 6 마무리
```

- US2 와 US3 는 서로 독립이다. 둘 다 US1 이 끝나야 시작한다.
- US1 안에서는 Red A 와 Red B 가 서로 독립이다. 한 번의 확인 왕복으로 묶으려면 둘을 연달아 RED 로 작성한 뒤 한 번에 확인받아도 된다.
- T015·T016(출처·추출기)은 Red B GREEN(파서·정리기) 뒤에 한다.

## 병렬 실행 예

- Phase 1: T002 와 T003 동시
- Phase 2: T005·T006·T008·T010 동시 → T007·T009
- US1: T015(구글 출처)와 T016(핵심어 추출기) 동시
- US2: T024 와 T025 동시
- 마무리: T028 과 T029 동시

## 구현 전략

1. **MVP = US1**
   - Phase 1~3 까지 하면 기사가 보인다.
   - 다만 출처 표기와 안내 문구(US2)는 안전 서비스에서 빠지면 안 되는 표시라, **운영 반영은 US2 까지 마친 뒤**에 한다.
2. **US3** 는 진행 중 사건에만 의미가 있어 마지막에 한다. US3 전에는 진행 중 사건도 처음 찾은 목록이 그대로 남는다.
3. **운영 반영 뒤** quickstart 3 으로 SC-001·SC-002 를 실측한다. 80% 미만이면 판정 단계 추가를 사용자와 검토한다.
