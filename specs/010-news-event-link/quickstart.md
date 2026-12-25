# Quickstart: 사건 관련 기사 검증

계약은 [contracts/news-api.md](contracts/news-api.md), 규칙은 [data-model.md](data-model.md), 결정 근거는 [research.md](research.md).

## 준비

세 명령 모두 저장소 루트에서 시작한다. 백엔드와 프론트는 계속 떠 있으므로 각각 다른 터미널에서 실행한다.

```bash
# 터미널 1: DB·Redis (백그라운드)
docker compose -f docker-compose.dev.yml up -d postgres redis

# 터미널 2: 백엔드 (.env.dev 를 셸에 올린 뒤)
cd backend && set -a && source ../.env.dev && set +a && ./gradlew bootRun

# 터미널 3: 프론트
cd frontend && npm run dev
```

로컬에서는 주기 수집이 돌지 않아 `news_feed_article` 이 비어 있다. 기사 화면(`FOUND`)을 보려면 사건 기간 안의 발행 시각과 대표 지역·유형 단어가 든 제목의 행을 직접 넣는다:

```sql
INSERT INTO news_feed_article (url, title, published_at)
VALUES ('https://www.yna.co.kr/view/LOCAL1', '청도 호우 피해', '<사건 첫 알림 시각>');
```

로컬 DB 에 사건이 있어야 한다(운영 사본 덤프). 처음 띄우면 `V153` 이 적용된다. 기사는 모아 둔 연합뉴스에서 거른다(연합뉴스 RSS, 키 없음. 주기 수집은 `prod` 프로필에서만 돈다), 기타 유형 사건을 열면 핵심어 추출로 LLM 을 부른다(사건당 약 $0.00005 — 비용이 드는 실행은 사용자 승인 후).

## 1. 자동 테스트

```bash
cd backend
./gradlew test --tests "*News*"
```

외부 호출 없이 통과해야 하는 핵심 동작:

1. 순수 규칙 단위 테스트: 제목에 지역명과 핵심어가 모두 있어야 남는다 / 진행 중 사건은 6시간 뒤에만 다시 찾고 종료된 사건은 다시 찾지 않는다 / 핵심어 정리에서 "OOO씨" 와 지역명이 빠진다 / RSS 제목 꼬리 " - 언론사" 를 뗀다.
2. `@IntegrationTest`(실제 Postgres, 출처·LLM 은 가짜 빈): 처음 요청은 검색·저장, 두 번째 요청은 출처를 다시 부르지 않음 / 실종자 사건은 `HIDDEN` 이고 출처 호출 0회 / 출처 실패 시 저장 목록 유지.

## 2. API 수동 확인

```bash
# 사건 상세에서 대표 sn
curl -s "localhost:8080/api/v1/events/<사건 id>" | jq '.representativeSn, .primaryDisasterType'
# 기사 — 처음엔 1~3초, 두 번째는 즉시
time curl -s "localhost:8080/api/v1/news/events/<대표 sn>" | jq '.data.status, (.data.articles | length)'
time curl -s "localhost:8080/api/v1/news/events/<대표 sn>" | jq '.data.searchedAt'
```

기대: 첫 요청 뒤 `event_news_search` 에 1행, 두 번째 요청의 `searchedAt` 이 첫 요청과 같다(종료된 사건이면 다시 찾지 않음).

확인할 사건 종류: 폭염(유형 동의어), 화재, 기타(핵심어 추출 — `event_news_search.keywords` 확인), 실종자(`HIDDEN`).

## 3. 정확도 측정 (SC-001·SC-002)

운영 반영 뒤 최근 30일 사건 30건을 무작위로 골라 기사 영역을 사람이 판정한다.
- SC-001: 표시 기사 중 사건을 다룬 기사 "N건 중 M건". 80% 미만이면 판정 단계 추가를 사용자와 검토.
- SC-002: 관련 기사가 출처에 있는데 영역이 빈 사건 "N건 중 M건".
- 사전 실측(사람이 판정, 2026-11-19)은 spec.md 가정 절에 있다: 일반 유형 47건 중 39건, 기타 유형 31건 중 26건.

## 4. 화면 확인

- 사건 상세(`/events/{id}`)와 영구 링크(`/archive/events/{sn}`)에서 같은 기사 목록이 보인다(FR-001).
- 기사 요청이 느려도(개발자 도구 네트워크 제한) 제목·타임라인은 먼저 뜬다(FR-007, SC-003).
- 실종자 사건은 기사 영역이 없다. 기사 제목을 누르면 새 탭으로 열린다.
- 모바일 폭은 `ui-checker` 로 점검한다.

## 5. 끄기 확인

`NEWS_ENABLED=false` 로 띄우면 기사 API 가 `HIDDEN` 을 돌려주고 화면에 기사 영역이 없다. 출처·LLM 호출 로그가 없다.
