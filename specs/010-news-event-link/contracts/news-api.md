# API 계약: 사건 관련 기사

## `GET /api/v1/news/events/{sn}`

사건의 관련 기사 목록. `sn` 은 사건에 속한 아무 알림의 sn 이어도 되며, 서버가 그 알림이 지금 속한 사건의 대표 sn 으로 해석한다(사건 영구 링크와 같은 규칙). 화면은 사건 상세 응답의 `representativeSn` 을 넘긴다. 인증 불필요(`X-Auth-Required: false`).

사건 상세(`GET /api/v1/events/{id}`)와 별도 요청이다. 처음 열리는 사건이면 이 요청 안에서 기사를 찾으므로 1~3초 걸릴 수 있다(research R1).

### 응답 200

```json
{
  "success": true,
  "message": "...",
  "code": 200,
  "data": {
    "representativeSn": 270090,
    "status": "FOUND",
    "source": "YONHAP",
    "searchedAt": "2026-11-19T14:02:11",
    "articles": [
      {
        "title": "폭염 속 부산 북구 986가구 정전…3시간여 만에 복구",
        "press": "연합뉴스",
        "publishedAt": "2026-08-09T21:40:00",
        "url": "https://www.yna.co.kr/view/AKR20261225050300004",
        "imageUrl": "https://img.yna.co.kr/photo/a.jpg"
      }
    ]
  }
}
```

| 필드 | 설명 |
|---|---|
| `representativeSn` | 해석된 대표 sn. 묶이지 않은 알림이면 null |
| `status` | 아래 표 |
| `source` | 출처 식별자. 화면은 이 값으로 출처 표기 문구를 고른다(FR-006). `HIDDEN` 이면 null |
| `searchedAt` | 마지막 검색 시도 시각(KST). 검색한 적 없으면 null |
| `articles` | 최대 5건, 표시 순서대로. `FOUND` 가 아니면 빈 배열 |

`articles[]` 에는 관련도 점수·순위 번호를 넣지 않는다(FR-006). 시각은 기존 API 와 같이 오프셋 없는 KST `LocalDateTime` 문자열이다.

`searchUrl`(HIDDEN 이면 null): "지역 + 유형" 뉴스 검색 주소. 기사가 없을 때 화면이 버튼으로 연다. `articles[].url` 은 연합뉴스 원문 주소이고 `imageUrl` 은 사진이 없으면 null 이다(research R12).

### `status`

| 값 | 의미 | 화면 |
|---|---|---|
| `FOUND` | 기사 1건 이상 | 목록 + 출처 표기 + 자동 검색 안내 |
| `NONE` | 찾았으나 없음, 또는 기타 유형인데 핵심어가 없음 | "관련 기사를 찾지 못했다" + 출처 표기 |
| `UNAVAILABLE` | 지금 찾을 수 없고 저장된 목록도 없음(출처 실패·거부로 중지 중·차례 대기 초과) | "잠시 후 다시 확인해 주세요" |
| `HIDDEN` | 실종자 사건, 사건에 묶이지 않은 알림, 기능 꺼짐 | 기사 영역을 그리지 않음 |

저장된 목록이 있으면 출처가 실패해도 `FOUND` 로 그 목록을 돌려준다(FR-007).

### 오류

| 상황 | 응답 |
|---|---|
| 수집된 적 없는 sn | 404 `DISASTER_ALERT_NOT_FOUND`(기존 ErrorCode 재사용) |
| 출처·LLM 실패 | 오류가 아니다 — 200 + `UNAVAILABLE`(또는 저장 목록) |

## 프론트엔드 계약

- `frontend/src/types/news.ts` — 위 응답의 zod 스키마 `ZEventNews`. 필드 이름은 백엔드와 같게.
- `frontend/src/api/newsApi.ts` — `fetchEventNews(sn)`.
- `frontend/src/lib/queries/useEventNews.ts` — 쿼리 키 `["eventNews", sn]`, `retry: false`, `staleTime` 5분. `sn` 이 null 이면 호출하지 않는다.
- 화면: `EventNewsSection`. 넓은 화면(1157px 이상)은 본문 오른쪽 340px 칸에 두고 스크롤해도 따라오며, 좁은 화면은 타임라인 섹션 아래에 둔다(research R8, 2026-11-29 사용자 결정). `HIDDEN` 이면 `EventDetailClient` 가 칸을 두지 않는다. 제목은 `target="_blank" rel="noopener noreferrer"` 로 새 탭(FR-012). 언론사·발행 시각(분 단위, FR-002)을 함께 보인다.
- i18n(`constants/i18n.ts`, ko/en/ja/zh): `news.title`, `news.disclaimer`, `news.sourceYonhap`, `news.opensSearch`, `news.searchButton`, `news.empty`, `news.unavailable`, `news.loading`. 기사 제목은 번역하지 않는다(명세 범위 밖).
