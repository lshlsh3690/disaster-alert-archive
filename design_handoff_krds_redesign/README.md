# Handoff: KRDS 기반 리디자인 (3a 표준형)

대상 저장소: `lshlsh3690/disaster-alert-archive` (branch `develop`, `frontend/`)

## Overview
재난 안전문자 아카이브의 대시보드, 재난 문자, 사건 목록, 통계, 커뮤니티 화면을 「디지털 정부 UI/UX 가이드라인」(KRDS) 표준형 스타일로 다시 디자인했습니다.
- 대시보드에서는 사이드 패널과 카드를 없애고 지도만 화면 가득 보여 줍니다. 지역 이름과 건수는 지도 위에 직접 표시합니다.
- 나머지 페이지는 기존 기능과 구성은 그대로 두고, 스타일만 KRDS 토큰으로 통일합니다.

## About the Design Files
이 폴더의 `.dc.html` 파일은 **HTML로 만든 디자인 참고본**입니다. 그대로 배포하는 코드가 아닙니다.
- 기존 Next.js + Tailwind + i18n 환경에서 저장소의 패턴(react-query 훅, `KoreaMap25D`, `useTranslation`)을 그대로 쓰면서 이 디자인을 다시 구현해 주세요.
- 샘플 데이터는 모두 가짜입니다. 실제 API 데이터와 기존 i18n 키를 사용해 주세요.
- 이 파일들은 별도 런타임(`support.js`)이 있어야 열립니다. 읽기 쉬운 참고 자료는 이 README와 인라인 스타일 값입니다.

## Fidelity
**High-fidelity.** 색상, 타이포그래피, 간격, 모서리 값은 최종값입니다. 기준 화면 크기는 1440×900(데스크톱)입니다. 모바일 화면은 디자인하지 않았으므로, 기존 반응형 규칙을 유지해 주세요.

## Global
- **서체:** `Pretendard GOV` (fallback: Pretendard, Noto Sans KR)
  - CDN: `https://cdn.jsdelivr.net/gh/orioncactus/pretendard@v1.3.9/dist/web/static/pretendard-gov.min.css`
- **본문 크기:** 17px. 최소 16px이고, 보조 정보와 배지만 13~15px을 허용합니다.
- **색 비율:** 60-30-10 원칙입니다. 배경과 중립색이 60%, 보조색이 30%, Primary가 10%입니다. 강조색은 5% 이하로 씁니다.
- **상태 표시:** 상태는 색만으로 구분하지 않습니다. 항상 텍스트 라벨(위급재난/긴급재난/안전안내 등)을 함께 표시합니다.
- **페이지 배경:** `#f4f5f6` (gray-5)
  - 대시보드에는 등고선 텍스처 `assets/bg/krds-contour.png`를 `center/cover`로 겹칩니다. 선 색은 `#346fb2`, 투명도는 0.11~0.2입니다.

### Header (모든 페이지 공통)
- 높이 64px, 배경 `#ffffff`, 하단 보더 `1px solid #cdd1d5`, 좌우 padding 32px.
- 3개 영역을 `space-between`으로 배치합니다.
- **왼쪽:** 로고 32px 원형 + "재난 안전문자 아카이브" (19px / 700 / letter-spacing -0.02em / `#1e2124`, nowrap). 로고를 누르면 대시보드로 이동합니다.
- **가운데 nav:**
  - 메뉴: 대시보드 · 재난 문자 · 사건 목록 · 통계 · 커뮤니티.
  - 17px, 각 항목 padding 0 10px, 높이 64px, nowrap, gap 4px.
  - 비활성: `#464c53` / 400.
  - 활성: `#0b50d0` / 700 + 하단 인디케이터 `inset 0 -3px 0 #256ef4`.
- **오른쪽:**
  - "관심지역", "한국어": 15px `#464c53`, padding 8px 10px.
  - "로그인" 버튼: 높이 40px, padding 0 16px, radius 6px, 배경 `#256ef4`, 글자 `#fff` / 700.
- 공식 배너("이 누리집은 대한민국 공식 전자정부 누리집입니다")는 정부기관 전용이므로 **넣지 않습니다**.

## Screens

### 1. 대시보드 (`/`, HomeClient.tsx 대체)
- 헤더 아래 전체 영역(1440×836)에 지도만 둡니다.
- **지도 (`KoreaMap25D` 재사용):**
  - 영역 중앙 정렬, 높이 800px, aspect 760/740.
  - drop-shadow: `0 12px 18px rgba(30,33,36,.12)`.
  - 입체 벽면: 같은 경로를 y+9 위치에 `#8a949e`로 칠합니다.
  - 상단 면 stroke: `#b1b8be` 1px.
- **지역 색 (오늘 건수, 5단계 램프):** `#ffffff`(0건) → `#d8e5fd` → `#86aff9` → `#256ef4` → `#0b50d0`(12건 이상). 1건 이상은 1~12를 단계 사이에서 보간합니다.
- **지도 위 라벨 (HTML 오버레이, 지역 중심 좌표):**
  - 건수 0인 지역: 지역 약칭만 13px `#6d7882`로 표시합니다.
  - 건수가 있는 지역: 이름(13px/700)과 그 아래 "N건"(17px/800)을 세로로 쌓습니다.
  - 채움이 진한 지역(6건 이상): 흰 글자에 어두운 halo `text-shadow: 0 0 3px rgba(10,20,40,.85) ×2, 0 1px 2px rgba(10,20,40,.9)`.
  - 그 외 지역: `#1e2124` 글자에 흰 halo `0 0 3px #fff ×3`.
  - 라벨 위치 보정 (viewBox 760×740 기준): 경기 [292,98], 서울 [256,160], 인천 [196,178]. 경기 라벨이 서울·강원 라벨과 겹치지 않게 합니다.
- **좌상단 타이틀 블록** (left 40px, top 32px):
  - "대시보드": 15px/700 `#256ef4`.
  - h1 "지역별 재난 문자 지도": 32px/700, -0.03em, `#1e2124`.
  - 부제 "2026.11.18 15:45 기준 · 오늘 재난문자 **34건** · 사용자 제보 **6건**": 17px `#464c53`, nowrap. 숫자는 `#1e2124` 굵게.
  - 그 아래 14px 간격으로 세그먼트 탭 "시도 | 시군구"를 둡니다.
    - 보더 `1px solid #b1b8be`, radius 6px, 15px/700, 각 항목 padding 8px 18px.
    - 선택: 배경 `#256ef4`, 글자 흰색. 비선택: `#464c53`.
- **우하단 범례** (right 24px, bottom 24px):
  - 흰 박스, 보더 `#cdd1d5`, radius 8px, padding 12px 14px.
  - 제목 "오늘 발생 건수": 15px/700.
  - 36×12 스와치 5개(gap 2px), 아래에 "0건 … 12건 이상"(13px `#464c53`).
- 기존 최신 재난 문자, 지역별 TOP 3, KPI 카드는 대시보드에서 빠집니다. 해당 정보는 재난 문자와 통계 페이지에 있습니다.

### 2. 재난 문자 (`/alerts`, AlertsClient.tsx)
- 컨테이너 padding 28px 40px.
- **페이지 헤더:**
  - breadcrumb "홈 › 재난 문자": 15px `#6d7882`.
  - h1: 32px/700.
  - 설명: 17px `#464c53`.
  - 오른쪽 버튼 두 개 (높이 44px, radius 6px, 17px/700):
    - "통계 보기": 보조 버튼, 흰 배경, 보더 `#b1b8be`.
    - "제보하기": 주요 버튼, `#256ef4`.
- **본문:** 2열 grid `minmax(0,1fr) 380px`, gap 20px.
- **필터 카드** (흰 배경, 보더 `#cdd1d5`, radius 12px, padding 20px):
  - 4열 grid, gap 12px.
  - 라벨: 15px/700 `#464c53`.
  - select: 높이 44px, 보더 `1px solid #8a949e`, radius 6px, 17px.
  - 필드: 시도 / 시군구(시도 선택 전에는 placeholder `#8a949e`) / 시작일 / 종료일 / 검색어(3칸 span).
  - 버튼: "초기화"(보조), "검색"(`#256ef4`).
  - 기존 재난 유형, 경보 단계, 출처 필드는 같은 스타일로 행을 추가하면 됩니다.
- **목록 카드:**
  - 상단 바 "총 N건 / 최신순 ▼": 15px, 하단 보더 `#e6e8ea`.
  - 항목: padding 16px 20px, 하단 보더 `#e6e8ea`.
    - 지역: 17px/700. 시간: 15px `#6d7882`.
    - 본문: 16px, line-height 1.6, `#464c53`, 2줄 clamp.
    - 배지: 14px/700, radius 4px, padding 2px 8px.
      - 재난 유형: `#f4f5f6` / `#464c53`.
      - 경보 단계: 아래 System 색 표 참고.
      - 사용자 제보: 흰 배경, 보더 `#cdd1d5` / `#58616a`.
  - 페이지네이션: 36px 정사각, 현재 페이지는 `#256ef4` 배경에 흰 글자, "‹ 이전 / 다음 ›".
- **오른쪽 열:**
  1. 미니 지도 카드: 폭 300px, 같은 색 램프. 안내 문구 "지역을 누르면 목록이 그 지역으로 좁혀집니다"(14px `#6d7882`). 기존 `onRegionSelect` 동작을 유지합니다.
  2. 요약 카드:
     - 총 건수 / 최다 지역 / 최다 유형: 16px, 라벨 `#464c53`, 값은 굵게.
     - 구분선 `#e6e8ea`.
     - "경보 단계 · 전국": 3칸 grid. 각 칸 radius 6px, 라벨 14px/700, 값 19px/800.

### 3. 사건 목록 (`/events`, EventsClient.tsx)
- 최대 폭 1040px, 가운데 정렬. 페이지 헤더는 재난 문자와 같은 형식입니다.
- **탭** "진행 중 / 종료 / 전체":
  - 하단 보더 `1px solid #cdd1d5`, 17px, 항목 padding 12px 20px.
  - 활성: `#1e2124`/700 + `inset 0 -3px 0 #256ef4`. 비활성: `#6d7882`.
- **필터 바** (카드 스타일, padding 16px 20px, flex-wrap, gap 10px):
  - 시도 select와 재난 유형 select: min-width 150px.
  - 검색 input: flex 1.
  - "검색" 버튼.
- **사건 카드** (흰 배경, 보더 `#cdd1d5`, radius 12px, padding 20px 24px, 카드 사이 gap 16px):
  - 제목: 19px/700.
  - 상태 배지: 14px/700, radius 4px.
    - 진행 중: `#fdefec` / `#bd2c0f`.
    - 종료: `#f4f5f6` / `#58616a`.
  - 메타 칩 (`#f4f5f6` 배경, 15px): 유형 · 지역 · "관련 문자 N건".
  - 기간: `#6d7882`.
  - 기존의 칩 클릭 필터(유형/지역)를 유지합니다.

### 4. 통계 (`/stats`)
- **페이지 헤더:** 오른쪽에 기간 세그먼트 "7일 | 30일 | 1년". 선택 항목은 `#256ef4` 배경입니다.
- **KPI 4칸 grid** (gap 16px):
  - 카드: padding 20px, radius 12px.
  - 라벨: 16px `#464c53`.
  - 값: 30px/800.
  - 보조: 14px `#6d7882`.
  - 기존 variant별 색 상단 보더와 이모지 아이콘은 **제거**합니다(강조색 5% 규칙).
- **본문:** 2열 grid `minmax(0,1fr) 400px`.
  - **일별 막대:** 높이 260px, gap 5px, 막대 radius 3px 3px 0 0. 막대 색 `#86aff9`, 마지막 날(오늘)만 `#256ef4`.
  - **재난 유형 분포:**
    - 라벨: 16px.
    - 바: 높이 8px, 트랙 `#e6e8ea`, 채움 `#256ef4`.
    - 유형별로 색을 다르게 쓰지 않습니다.
  - **경보 단계별:** System 색 3칸, 값 21px/800.

### 5. 커뮤니티 (`/community`)
- 최대 폭 1040px.
- **헤더:** 오른쪽에 "글쓰기" 주요 버튼. 기존 권한 규칙을 유지합니다(공지는 ADMIN만, 자유게시판은 로그인 사용자).
- **탭** "공지사항 / 자유게시판": 사건 목록과 같은 스타일입니다.
- **게시판 표:**
  - 상단 `2px solid #1e2124`.
  - 헤더 행: 배경 `#f4f5f6`, 15px/700. 열 구성 `72px | 1fr | 120px | 120px` (번호/제목/작성자/작성일).
  - 행: padding 14px 16px, 16px, 하단 보더 `#e6e8ea`.
  - 제목 셀: 제목(700, ellipsis)과 그 아래 본문 한 줄 미리보기(15px `#6d7882`, ellipsis)를 둡니다.

## Interactions & Behavior
- 헤더 nav를 누르면 해당 라우트로 이동하고, 활성 표시는 현재 경로를 따릅니다.
- 탭(사건 목록, 커뮤니티)은 기존처럼 URL 쿼리와 동기화합니다.
- 대시보드 지도에서 지역을 클릭하면 기존처럼 `/alerts?sido=...`로 이동합니다.
- hover:
  - 링크와 보조 버튼: 보더와 글자를 `#256ef4`로 바꿉니다.
  - 주요 버튼: 배경을 `#0b50d0`으로 바꿉니다.
  - 목록 행: 배경을 `#ecf2fe`로 바꿉니다.
- focus: `outline 2px solid #256ef4; outline-offset 2px`.
- 로딩과 빈 상태는 기존 문구를 그대로 쓰고, 16px `#6d7882`로 표시합니다.

## Design Tokens (KRDS 표준형, 사용한 값)
> ⚠️ 가이드라인 PDF의 색상표가 이미지로 되어 있어 hex를 직접 추출하지 못했습니다. 아래 값은 KRDS 공개 토큰 기준이므로, 공식 토큰 파일(krds-uiux)과 한 번 대조해 주세요.

| 토큰 | 값 | 용도 |
|---|---|---|
| primary-5 | #ecf2fe | hover 배경 |
| primary-10 | #d8e5fd | 지도 램프 |
| primary-30 | #86aff9 | 지도 램프, 막대 |
| primary-50 | #256ef4 | 주요 버튼, 활성 인디케이터 |
| primary-60 | #0b50d0 | 활성 nav 글자, 램프 최대, hover |
| gray-0 | #ffffff | surface |
| gray-5 | #f4f5f6 | 배경, 칩 |
| gray-10 | #e6e8ea | 행 구분선 |
| gray-20 | #cdd1d5 | 카드 보더 |
| gray-30 | #b1b8be | 보조 버튼 보더, 지도 stroke |
| gray-40 | #8a949e | input 보더, placeholder |
| gray-50 | #6d7882 | 보조 텍스트 |
| gray-60 | #58616a | |
| gray-70 | #464c53 | 본문 보조 |
| gray-90 | #1e2124 | 기본 텍스트 |
| secondary-50 | #346fb2 | 배경 등고선 |
| info 5/60 | #e7f4fe / #085a98 | 안전안내 |
| warning 5/60 | #fff3db / #8a5c00 | 긴급재난 |
| danger 5/60 | #fdefec / #bd2c0f | 위급재난, 진행 중 |

- **Radius:** 4px(배지), 6px(버튼, input, 세그먼트), 8px(범례), 12px(카드).
- **간격:** 4 / 8 / 10 / 12 / 16 / 20 / 24 / 28 / 32 / 40px.
- **그림자:** 카드에는 쓰지 않고 보더로 구분합니다. 지도만 drop-shadow를 씁니다.
- **타이포 스케일:** 13 / 14 / 15 / 16 / 17(본문) / 19 / 21 / 30 / 32px. 굵기는 400 / 700 / 800.

## Assets
- `assets/apple-icon-180.png`: 저장소 `frontend/public/icons/apple-icon-180.png`와 같은 파일입니다.
- `assets/koreaSido.data.ts`: 저장소 `frontend/src/components/map/koreaSido.data.ts`와 같은 파일입니다. 시도 경계 경로입니다.
- `assets/bg/krds-contour.png`: 대시보드 배경 등고선 텍스처(1600×1000, 투명 PNG)입니다. 코드로 생성했으며 `public/`에 추가해야 합니다.

## Files
- `KRDS Site.dc.html`: 다섯 페이지 전체 디자인입니다. `variant="a"`가 확정안입니다.
- `Dashboard Proposals.dc.html`: 확정안(3a)을 1440×900으로 보여 주는 래퍼입니다.
- 매핑:
  - 대시보드 → `frontend/src/app/HomeClient.tsx`, `dashboard.css`, `components/map/KoreaMap25D*`
  - 재난 문자 → `frontend/src/app/alerts/AlertsClient.tsx`
  - 사건 목록 → `frontend/src/app/events/EventsClient.tsx`
  - 통계 → `frontend/src/app/stats/*`
  - 커뮤니티 → `frontend/src/app/community/page.tsx`
  - 헤더 → `frontend/src/components/layout/Header.tsx`
  - 토큰 → `frontend/src/app/globals.css`의 CSS 변수(`--blue`, `--line`, `--ink` 등)를 위 KRDS 값으로 교체합니다.
