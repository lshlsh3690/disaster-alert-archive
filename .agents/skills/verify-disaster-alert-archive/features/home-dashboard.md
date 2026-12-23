# 홈 대시보드 (/)

진입 트래픽이 가장 몰리는 첫 화면. 고른 기간(오늘 또는 최근 7일, 기본은 최근 7일)의 재난문자·사용자 제보 건수와
지역별 지도를 보여준다. 최근 7일은 KST 오늘을 포함해 앞의 6일까지다(`frontend/src/lib/kstDate.ts`, 백엔드 `DashboardWindow`).
`page.tsx`가 `fetchDashboardSummary`를 SSR로 미리 받아 `HydrationBoundary`로 내려보낸다(`force-dynamic`이라
빌드 시점 값이 굳지 않는다). 요약 응답 하나에 오늘·최근 7일 건수가 함께 들어 있어 기간을 바꿔도 다시 요청하지 않는다.

## Sub-features

- `home-summary-cards` 제목 아래 한 줄 요약("최근 7일 재난문자 N건 · 최근 7일 사용자 제보 N건"). 건수를 누르면 고른 기간의
  시작일·종료일을 붙인 `/alerts`로 간다.
- `home-period` `aria-label="기간"`인 세그먼트(오늘 | 최근 7일). 요약 문구·건수, 지도 건수·색, 범례, 지도에서 여는 목록의 날짜가 함께 바뀐다.
  오늘은 색 상한 12건 고정, 최근 7일은 그 기간 최댓값까지 늘린다.
- `home-map-view` 지역별 건수를 보여주는 폴리곤 지도, `aria-label="보기 단위"`인 세그먼트(시도 | 시군구)로 보기 전환.
- `home-nav` 상단 네비게이션에서 다른 화면(재난 문자/사건 목록/통계/커뮤니티)으로 이동.

## How to get to it (user POV)

- 루트 URL(`/`) 직접 진입 — 로그인 불필요.
- 다른 화면에서 로고/홈 메뉴 클릭.

## Driving it with frontend/scripts/ui-screenshot.mjs

Preconditions:

- ../SKILL.md Launch 절대로 백엔드·프론트 기동 완료.
- `curl -s http://localhost:3000/`가 200을 반환(최초 1회 "데우기", alerts-list.md에서 실제로 필요했던 것과 동일 함정).

- **(아직 안 돌림) 기본 진입.** `MSYS_NO_PATHCONV=1 node scripts/ui-screenshot.mjs / .verify-evidence`. 요약 카드 숫자와
  `curl http://localhost:8080/api/v1/alerts/dashboard/summary` 응답을 대조해야 한다.
- **(아직 안 돌림) 지도 보기 전환.** `role=radiogroup`(`aria-label`은 `dashboard.mapViewLabel` i18n 키 — 실제 렌더링된
  한글 라벨은 화면에서 직접 확인 필요) 안의 옵션을 클릭해 지도가 다시 그려지는지 확인.

## Gotchas

- `export const dynamic = "force-dynamic"`이라 매 요청마다 서버에서 다시 렌더링한다 — 정적 캐시된 화면을 본 게
  아닌지 헷갈리지 말 것(빌드된 프로덕션 번들이 아니라 `npm run dev`로 떠 있는 한 문제되지 않는다).
- "오늘"을 고르면 당일 기준이라, `/alerts`와 마찬가지로 오늘 수신분이 없으면 0으로 보여도 정상이다.
- 날짜는 서버·브라우저 시간대와 상관없이 KST로 계산한다. 브라우저 시간대를 바꿔(Playwright `timezoneId`) 링크의 날짜가 KST인지 확인할 수 있다.
- 이 파일은 코드 리딩만으로 작성됐다 — 실제 셀렉터(지도 보기 전환 라벨 등)는 drive 전에 화면에서 직접 확인해야 한다.
