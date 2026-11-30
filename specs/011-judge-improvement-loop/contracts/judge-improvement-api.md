# API 계약: 판사 개선 순서

모든 엔드포인트는 기존 `ClusteringAdminController`(`/api/v1/admin/clustering`, 클래스 단위 `@PreAuthorize("hasRole('ADMIN')")`)에 붙는다. 일반 회원은 403, 비로그인은 401 이고, 그때 LLM 호출·저장·전환은 없다(FR-022). 응답은 공용 `ApiResponse`, 오류는 `CustomException` + `ErrorCode` 다. 회원 id 는 `@AuthenticationPrincipal(expression = "id")` 에서 온다.

비율 필드(`Ratio`)는 008 과 같은 모양이다: `{ "num": 127, "den": 141, "percent": 90.1 }`(분모 0 이면 `percent: null`).

## 1단계: 판사가 틀린 쌍 정리 (무료)

### `GET /judge-mistakes`

LLM 호출 없음(FR-004). 화면을 열 때마다 다시 계산한다.

```json
{
  "productionVersion": "v2",
  "sources": { "pairLabels": 0, "evalSetPairs": 225 },
  "totalMistakes": 21,
  "groups": [
    {
      "direction": "HUMAN_SAME_JUDGE_DIFF",
      "disasterType": "산불",
      "count": 8,
      "pairs": [
        {
          "alertA": { "id": 25874, "sentAt": "2025-03-27T09:38:00", "type": "산불", "message": "…" },
          "alertB": { "id": 26059, "sentAt": "2025-03-26T16:03:00", "type": "산불", "message": "…" },
          "labels": [
            { "source": "EVAL_SET", "label": "SAME", "staleCriteria": false }
          ],
          "judgeVerdict": "DIFF",
          "judgeVersion": "v2"
        }
      ]
    }
  ]
}
```

- `sources` 는 틀린 쌍이 아니라 출처별로 **판정과 견준 라벨 쌍 수**다(FR-005 "그 이유(라벨 수)"). `totalMistakes = 0` 이면 `groups` 는 빈 배열이고 화면은 "판사가 틀린 쌍 없음"과 이 수를 보인다.
- `labels` 는 같은 쌍의 출처별 라벨이다. 두 출처 라벨이 다르면 둘 다 들어간다. `staleCriteria` 는 `PAIR_LABEL` 출처에서만 true 가 될 수 있다.
- 묶음 정렬·유형 규칙은 [data-model.md](../data-model.md) 7절.

## 2단계: 개선안 초안 (유료, 승인 후)

### `GET /judge-drafts/preview`

LLM 호출 없음. 초안에 넣을 쌍 = 지금 `GET /judge-mistakes` 의 모든 쌍.

```json
{
  "baseVersion": "v2",
  "model": "gpt-4o",
  "pairCount": 21,
  "estimatedUsd": 0.0650,
  "approvalKey": "9f2c…",
  "available": true,
  "unavailableReason": null
}
```

- 틀린 쌍이 0이면 `available: false`, `unavailableReason: "NO_MISTAKES"`, `approvalKey: null`(스토리 2 시나리오 6).

### `POST /judge-drafts`

```json
{ "approvalKey": "9f2c…", "estimatedUsd": 0.0650 }
```

- 서버가 대상을 다시 계산해 `approvalKey` 가 다르면 **409 `JUDGE_APPROVAL_STALE`**, 호출 없음. 틀린 쌍이 0이면 **400 `JUDGE_DRAFT_NO_PAIRS`**.
- 통과하면 LLM 을 **한 번** 부르고 동기로 답한다(1회 호출, 수십 초 이내). 결과:

```json
{
  "draftId": 7,
  "status": "GENERATED",
  "baseVersion": "v2",
  "baseInstructions": "너는 한국 재난문자 …",
  "draftInstructions": "너는 한국 재난문자 …(고친 문장)",
  "rationale": "산불 확산 대피명령을 …",
  "pairCount": 21,
  "estimatedUsd": 0.0650,
  "actualUsd": 0.0412,
  "failureReason": null
}
```

- 응답 형식이 어긋나거나 호출이 실패하면 HTTP 200 에 `status: "FAILED"`, `draftInstructions: null`, `failureReason` 채움. 든 비용은 `actualUsd` 로 보인다(spec 예외 상황). 호출 실패는 토큰을 알 수 없어 0 이다.

### `POST /judge-drafts/{draftId}/save`

초안을 후보 버전으로 저장한다. LLM 호출 없음.

```json
{ "version": "v3", "model": "gpt-4o-mini", "instructions": "관리자가 고친 지시문 전문" }
```

- `version`: `^v[0-9]+$`, 이력에 있으면 **409 `JUDGE_VERSION_DUPLICATE`**(FR-008).
- `model`: `JudgeModelPricing` 에 없으면 **400 `JUDGE_MODEL_UNSUPPORTED`**.
- `instructions`: 비어 있으면 400(`@Valid`).
- 초안이 `GENERATED` 가 아니면 **409 `JUDGE_DRAFT_ALREADY_RESOLVED`**. 없는 초안은 **404 `JUDGE_DRAFT_NOT_FOUND`**.
- 결과: 아래 `GET /judge-versions` 의 버전 항목 하나. 운영 판사는 바뀌지 않는다.

### `POST /judge-drafts/{draftId}/discard`

본문 없음. 초안을 `DISCARDED` 로 둔다. 비용 기록은 남는다. 상태 오류는 save 와 같다.

### `GET /judge-drafts`

초안 기록 목록(최신 먼저). 항목마다 `draftId`, `status`, `baseVersion`, `pairCount`, `estimatedUsd`, `actualUsd`, `createdAt`, `savedAsVersion`(저장됐으면 버전 이름).

## 3단계: 일치율 재측정 (유료, 승인 후)

### `GET /judge-versions/{version}/measurement-preview`

LLM 호출 없음. 쌍마다 프롬프트를 조립해 글자 수로 비용을 추정한다(research R9).

```json
{
  "subjectVersion": "v3",
  "baselineVersion": "v2",
  "dataset": "cluster-eval-2026-11",
  "datasetPairs": 272,
  "excluded": { "humanUnsure": 47, "usedInDraft": 21, "missingAlert": 0 },
  "targetPairs": 204,
  "estimatedUsd": 0.0950,
  "approvalKey": "41ab…",
  "available": true,
  "unavailableReason": null
}
```

- 불가 사유: `MEASUREMENT_RUNNING`(이미 진행 중), `IS_PRODUCTION`(운영 판사 자신은 비교 대상이 없어 이 버튼으로 재지 않는다), `NO_TARGET_PAIRS`(대상 0쌍).
- 없는 버전은 **404 `JUDGE_VERSION_NOT_FOUND`**.

### `POST /judge-versions/{version}/measurements`

```json
{ "approvalKey": "41ab…", "estimatedUsd": 0.0950 }
```

- 지문이 다르면 **409 `JUDGE_APPROVAL_STALE`**, 진행 중 측정이 있으면 **409 `JUDGE_MEASUREMENT_RUNNING`**(부분 UNIQUE 인덱스로 보장). 둘 다 호출 없음.
- 통과하면 측정 행을 `RUNNING` 으로 만들고 **202** 와 `{ "runId": 12 }` 를 돌려준다. 판정은 백그라운드에서 돈다.

### `GET /judge-measurements/{runId}`

진행 중이면 화면이 3초마다 부른다.

```json
{
  "runId": 12,
  "status": "COMPLETED",
  "subjectVersion": "v3",
  "baselineVersion": "v2",
  "targetPairs": 204,
  "judgedPairs": 204,
  "excluded": { "humanUnsure": 47, "usedInDraft": 21, "missingAlert": 0 },
  "subject": {
    "same": { "num": 120, "den": 128, "percent": 93.8 },
    "diff": { "num": 70, "den": 74, "percent": 94.6 },
    "judgeUnsure": 1, "formatFailures": 0, "callFailures": 1
  },
  "baseline": {
    "same": { "num": 113, "den": 128, "percent": 88.3 },
    "diff": { "num": 67, "den": 74, "percent": 90.5 },
    "judgeUnsure": 2, "formatFailures": 0, "callFailures": 0
  },
  "estimatedUsd": 0.0950,
  "actualUsd": 0.0611,
  "approvedBy": 1,
  "startedAt": "2026-11-21T10:00:00",
  "finishedAt": "2026-11-21T10:06:12"
}
```

- `RUNNING` 동안 `subject`·`baseline` 은 null 이고 `judgedPairs` 만 는다. `ABORTED` 면 결과를 일치율로 쓰지 않으며 `subject`·`baseline` 은 null, 비용은 남는다(FR-014).
- 위 숫자는 모양 설명용 예시이고 실제 측정값이 아니다.

### `GET /judge-measurements`

측정 목록(최신 먼저). 항목마다 `runId`, `status`, `subjectVersion`, `baselineVersion`, `targetPairs`, `actualUsd`, `startedAt`, `finishedAt`. 옮겨 온 측정(v1·v2)도 `origin: "LEGACY_IMPORT"` 로 함께 나온다.

## 4단계: 운영 판사 전환 (무료)

### `POST /judge-production`

```json
{ "version": "v3", "acknowledged": true }
```

- `acknowledged` 가 true 가 아니면 400(FR-017 — 경고 확인 없이 보낸 요청).
- 공식 일치율이 없으면 **400 `JUDGE_SWITCH_NOT_MEASURED`**, 이미 운영 판사면 **400 `JUDGE_SWITCH_ALREADY_PRODUCTION`**, 없는 버전은 404.
- 결과: `{ "fromVersion": "v2", "toVersion": "v3", "switchedBy": 1, "switchedAt": "…" }`. 진행 중인 일일 채점은 시작할 때의 버전으로 끝난다(FR-019).

### `GET /judge-production/history`

전환 기록(최신 먼저): `fromVersion`, `toVersion`, `switchedBy`, `switchedAt`(FR-020). 시드 줄은 `fromVersion: null`, `switchedBy: null`.

## 기존 엔드포인트 변경

### `GET /judge-versions` (008)

카탈로그 대신 DB 에서 읽는다. 버전 항목에 필드를 더한다(기존 필드는 그대로).

```json
{
  "versions": [
    {
      "version": "v2",
      "model": "gpt-4o-mini",
      "measuredOn": "2026-11-18",
      "sameAgreement": { "num": 127, "den": 141, "percent": 90.1 },
      "diffAgreement": { "num": 74, "den": 81, "percent": 91.4 },
      "firstScoredDate": "2026-11-18",
      "lastScoredDate": "2026-11-19",
      "scoredDays": 2,
      "production": true,
      "origin": "LEGACY_IMPORT",
      "measuredPairs": 225,
      "everProduction": true,
      "switchable": false,
      "switchBlockedReason": "ALREADY_PRODUCTION"
    }
  ]
}
```

- 정렬: 만든 시각 최신 먼저(지금 카탈로그 순서와 같은 v2, v1).
- `measuredPairs` 는 공식 일치율을 잰 쌍 수(판사 UNSURE 포함). 화면은 이 값이 다른 버전끼리 일치율을 그대로 비교하지 말라고 표시한다(FR-002).
- `everProduction: false` 인 후보는 "전환한 적 없음"으로 보인다(spec 예외 상황).

### 새 `ErrorCode`

| 코드 | HTTP | 경우 |
|---|---|---|
| `JUDGE_VERSION_NOT_FOUND` | 404 | 없는 버전 |
| `JUDGE_VERSION_DUPLICATE` | 409 | 이미 있는 버전 이름 |
| `JUDGE_MODEL_UNSUPPORTED` | 400 | 단가표에 없는 모델 |
| `JUDGE_DRAFT_NOT_FOUND` | 404 | 없는 초안 |
| `JUDGE_DRAFT_ALREADY_RESOLVED` | 409 | 이미 저장·버림·실패한 초안 |
| `JUDGE_DRAFT_NO_PAIRS` | 400 | 틀린 쌍 0 |
| `JUDGE_APPROVAL_STALE` | 409 | 미리보기 뒤 대상이 바뀜 |
| `JUDGE_MEASUREMENT_RUNNING` | 409 | 진행 중 측정 있음 |
| `JUDGE_SWITCH_NOT_MEASURED` | 400 | 공식 일치율 없는 버전으로 전환 |
| `JUDGE_SWITCH_ALREADY_PRODUCTION` | 400 | 이미 운영 판사 |

모두 4xx 라 `GlobalExceptionHandler` 가 `warn` 이하로 남긴다(CLAUDE.md 로그 레벨 규칙). 초안·재측정의 LLM 호출 실패는 예외로 던지지 않고 기록 상태(`FAILED`/`CALL_FAILURE`)로 남기며 `warn` 으로 적는다. 재측정이 시작 후 우리 코드 오류로 멈추면 `ABORTED` 로 두고 `error` 로 적는다(사람이 봐야 하는 경우).
