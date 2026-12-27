# 구현 계획: 재난 사건 관련 뉴스 기사 연결

**브랜치**: `feature/news-crawling` | **날짜**: 2026-11-19 | **명세**: [spec.md](spec.md)

**입력**: `specs/010-news-event-link/spec.md`의 기능 명세

## 요약

사건 상세 화면의 오른쪽 여백(좁은 화면에서는 타임라인 아래)에 그 사건을 다룬 뉴스 기사를 최대 5건 보여준다(research R8, 2026-11-29 사용자 결정). 각 기사는 제목, 언론사, 발행 시각, 링크로 표시한다.

- **검색**
  - 출처는 구글 뉴스 RSS 검색이다.
  - 검색어는 대표 지역 + 유형 동의어로 만든다. "기타" 유형은 유형 이름 대신 LLM 이 문자 본문에서 뽑은 핵심어를 쓴다.
  - 제목에 지역명과 핵심어가 모두 든 기사, 그리고 사건 기간 안에 발행된 기사만 남긴다.
  - 실종자 사건에는 기사 영역을 두지 않는다.
- **찾는 시점**
  - 화면이 별도 API(`GET /api/v1/news/events/{sn}`)를 부를 때, 저장된 목록이 없거나 다시 찾을 때(진행 중 사건, 6시간마다)만 그 요청 안에서 동기로 검색한다.
  - 같은 사건의 동시 요청은 하나로 병합한다.
  - 출처 호출은 전역 2초 간격으로 제한하고, 출처가 거부하면 30분 멈춘다(research R1·R2).
- **저장**: 대표 알림 sn 을 키로 두 표에 저장한다(data-model).

## 기술 컨텍스트

**언어/버전**: Java 17 (Spring Boot 3.4.4), TypeScript (Next.js App Router)

**주요 의존성**:
- 백엔드: Spring Web(`RestClient`), Spring Data JPA, Spring AI(`ChatModel`, 핵심어 추출은 gpt-6-luna), JDK XML 파서. 새 라이브러리는 없다.
- 프론트엔드: React Query, zod, react-i18next.

**저장소**: PostgreSQL. 새 표 2개(`event_news_search`, `event_news_article`), Flyway `V153`.

**테스트**:
- 순수 규칙: JUnit 단위 테스트.
- 서비스 흐름: `@IntegrationTest`. 출처 포트와 핵심어 추출기는 가짜 빈으로 바꾼다(헌법 III — 외부 호출 없이 결정적으로 검증).
- 프론트엔드: jest(`newsApi` 스키마).

**대상 플랫폼**: 단일 인스턴스 운영 서버(맥북 셀프호스팅, Docker Compose), 모바일·데스크톱 브라우저

**프로젝트 유형**: web-service + 웹 프론트엔드

**성능 목표**:
- 사건 상세 화면이 뜨는 시간은 기사 기능이 없을 때와 같아야 한다(SC-003). 기사는 별도 요청이다.
- 기사 요청은 처음 열린 사건만 1~3초 걸리고, 그 뒤로는 DB 조회만 한다.

**제약사항**:
- 출처 호출은 사건마다 한 번(진행 중 사건은 6시간마다 한 번), 전역 2초 간격, 거부 시 30분 중지(FR-009).
- 요청 스레드는 차례를 기다리느라 5초를 넘게 잡지 않는다.
- LLM 은 기타 유형 사건마다 평생 한 번만 부른다.

**규모/범위**:
- 사건 약 3.5만 건 중 화면이 열리는 것만 검색한다.
- 새 사건은 월 수백 건, 그중 기타 유형은 월 약 35건이다.

## 헌법 검사

*게이트: Phase 0 research 이전에 통과해야 함. Phase 1 design 이후 재검사.*

| 원칙 | 판정 | 근거 |
|---|---|---|
| I. 가독성과 단순성 | 통과 | 대기열·작업자·Redis 잠금을 두지 않고 동기 검색에 간격 제한만 붙였다(R1·R2). RSS 라이브러리를 들이지 않는다(R4). 기사 표와 연결 표를 합쳤다(data-model) |
| II. 계층형 아키텍처 | 통과 | `NewsController → EventNewsService → 리포지토리`. 응답은 `ApiResponse`, 없는 sn 은 기존 `ErrorCode.DISASTER_ALERT_NOT_FOUND`. 출처·LLM 실패는 예외가 아니라 상태값(`UNAVAILABLE`)으로 다룬다(오류가 아닌 정상 흐름) |
| III. 검증 가능한 변경 | 통과 | 순수 규칙은 단위 테스트한다. 서비스는 `@IntegrationTest` 에서 출처·추출기를 가짜로 바꿔 실제 구글·OpenAI 호출 없이 검증한다. 실제 출처 확인은 quickstart 수동 절차로 한다 |
| IV. 정직한 문서화 | 통과 | 실측 수치와 판정 주체(사람 판단)를 spec 가정 절에 남겼다. 받아들인 한계(다중 인스턴스 중복 검색, 이름 없는 실종 문자)는 research 에 적었다 |
| V. 한글 커밋 | 통과 | 해당 없음(작업 시 스킬 사용) |
| VI. 순수 도메인 규칙 | 통과 | 지역명·유형 동의어·핵심어 정리·기간·제목 조건·다시 찾기 판정·RSS 파싱·간격 제한은 JPA·Spring import 없는 클래스로 둔다(data-model 표). 출처는 포트 `NewsSource` 를 처음부터 둔다. 같은 역할의 연동 대상이 둘 이상이 되는 경계(구글 → 네이버 대체 전제, FR-010)라 원칙의 예외 조항에 해당한다. 핵심어 추출기는 구현이 하나라 포트 없이 service 로 둔다 |
| VII. 맥락 경계 | 통과 | `domain/news` 는 알림·사건 맥락의 리포지토리를 주입하지 않는다. `DisasterAlertQueryService.findAlertSummary`, `EventQueryService.newsSubject`(새 메서드)를 거친다. 저장은 대표 sn 숫자로만 참조하고 `@ManyToOne`·외래 키가 없다 |

Phase 1 설계 후 재검사도 같은 결과다. 위반 사항이 없으므로 복잡도 추적 절은 비워 둔다.

## 프로젝트 구조

### 문서 (이 기능)

```text
specs/010-news-event-link/
├── spec.md
├── plan.md              # 이 파일
├── research.md          # 결정 R1~R10
├── data-model.md        # 표 2개, 상태 전이, 순수 규칙 클래스
├── quickstart.md        # 검증 절차
├── contracts/
│   └── news-api.md      # GET /api/v1/news/events/{sn} + 프론트 계약
└── checklists/requirements.md
```

### 소스 코드

```text
backend/src/main/java/com/disaster/alert/alertapi/
├── domain/news/
│   ├── controller/NewsController.java          # GET /api/v1/news/events/{sn}
│   ├── service/
│   │   ├── EventNewsService.java                # 조율: sn 해석 → 대상 판정 → 다시 찾기 판정 → 병합·간격 → 검색 → 저장
│   │   └── NewsKeywordExtractor.java            # 기타 유형 핵심어 LLM 추출(ChatModel, temperature 0, JSON)
│   ├── source/
│   │   ├── NewsSource.java                      # 포트(헌법 VI 예외)
│   │   ├── NewsSourceException.java             # 실패 / 거부 구분
│   │   ├── GoogleNewsRssSource.java             # RestClient(연결 3s·읽기 5s) + 검색어 조립
│   │   └── GoogleNewsRssParser.java             # 순수, JDK XML
│   ├── model/
│   │   ├── EventNewsSearch.java                 # @Entity
│   │   ├── EventNewsArticle.java                # @Entity
│   │   ├── NewsRegionName.java  NewsTypeKeywords.java  NewsKeywordSanitizer.java
│   │   ├── NewsPeriod.java  NewsTitleFilter.java  NewsRefreshPolicy.java
│   │   ├── NewsSearchQuery.java  NewsItem.java  NewsSearchThrottle.java   # 순수
│   ├── repository/EventNewsSearchRepository.java  EventNewsArticleRepository.java
│   ├── dto/EventNewsResponse.java               # 응답 1타입, 기사 목록은 중첩 record
│   └── config/NewsProperties.java               # @ConfigurationProperties("news")
├── domain/event/service/EventQueryService.java  # + newsSubject(eventId)
├── domain/event/dto/EventNewsSubject.java       # 새 record
└── resources/
    ├── application.yml                          # + news.* (enabled 는 ${NEWS_ENABLED:true})
    └── db/migration/V153__create_event_news.sql

backend/src/test/java/.../domain/news/
├── model/*Test.java                              # 순수 규칙 단위 테스트
├── source/GoogleNewsRssParserTest.java           # 고정 XML 픽스처
└── service/EventNewsServiceIntegrationTest.java  # @IntegrationTest, 가짜 NewsSource·추출기

frontend/src/
├── types/news.ts                 # ZEventNews
├── api/newsApi.ts (+ newsApi.test.ts)
├── lib/queries/useEventNews.ts
├── components/EventNewsSection.tsx
├── app/events/[id]/EventDetailClient.tsx   # 1157px 이상은 본문 오른쪽 기사 칸(그리드·sticky), 그보다 좁으면 타임라인 아래(R8)
└── constants/i18n.ts                       # news.* 키 (ko/en/ja/zh)

.env.example                                # + NEWS_ENABLED
```

**구조 결정**: 기존 web-service + frontend 구조를 따른다. 기사 기능은 새 맥락 `domain/news` 에 모은다. 사건 맥락에는 조회 메서드 하나와 DTO 하나만 더한다. 사건 영구 링크 화면(`/archive/events/{sn}`)은 `EventDetailClient` 를 재사용하므로 따로 고치지 않는다.

## 구현 순서

백엔드는 Red → 사용자 확인 → Green(CLAUDE.md). 순수 규칙부터 쌓아, 서비스 통합 테스트가 그 규칙들을 조립만 검증하게 한다.

1. **순수 규칙**: `NewsRegionName`·`NewsTypeKeywords`·`NewsPeriod`·`NewsTitleFilter`(FR-003a·FR-004), `NewsRefreshPolicy`(FR-008), `NewsKeywordSanitizer`(FR-011), `GoogleNewsRssParser`(FR-012). 핵심 동작만 2~4개씩 테스트한다.
2. **저장**: `V153`, 엔티티 2개, 리포지토리.
3. **사건 맥락 조회**: `EventQueryService.newsSubject`.
4. **출처·추출기**: `NewsSource` + `GoogleNewsRssSource`, `NewsKeywordExtractor`, `NewsSearchThrottle`.
5. **서비스·API**: `EventNewsService`, `NewsController`, `NewsProperties`, `.env.example`. 통합 테스트(처음 검색·재사용·실종자 `HIDDEN`·실패 시 목록 유지).
6. **프론트엔드**: 타입·API·쿼리·섹션·i18n. 프론트 TDD 규칙(Red 확인 후 Green)을 따른다.
7. **수동 확인**: quickstart 2·4·5. 운영 반영 뒤 SC-001·SC-002 실측(quickstart 3).

## 받아들인 한계

- 인스턴스가 둘 이상이 되면 같은 사건을 인스턴스마다 한 번씩 찾을 수 있다. 지금 운영은 단일 인스턴스다(R2).
- 이름이 없는 실종 문자는 실종자 판정에 걸리지 않아 기사 영역이 생길 수 있다. 검색어에서 이름은 빠진다(R7).
- 구글 경유 링크를 그대로 쓴다. 구글이 링크 형식을 바꾸면 저장된 옛 링크가 깨질 수 있다(R4).

## 복잡도 추적

헌법 검사 위반 없음.
