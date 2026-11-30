# 데이터 모델: 판사 개선 순서 자동화

**명세**: [spec.md](spec.md) | **결정 기록**: [research.md](research.md)

새 테이블 6개(V144 스키마, V145 272쌍 시드, V146 v1·v2 시드). 기존 `clustering_daily_score`·`clustering_daily_score_pair`·`clustering_pair_label`·`disaster_alert` 는 읽기만 하고 고치지 않는다. 이미 저장된 일일 점수 줄(`judge_version`·`agreement_*`)도 그대로다(FR-018).

회원은 모두 id(BIGINT)만 저장하고 외래 키를 걸지 않는다(헌법 VII, 009 `clustering_pair_label` 과 같은 방침). 알림 쌍은 늘 `alert_a < alert_b` 로 정규화한다.

## 1. `judge_version` — 판사 버전 (엔티티 `JudgeVersion`)

| 열 | 타입 | 설명 |
|---|---|---|
| `version` | VARCHAR(16) PK | 버전 이름(`v1`, `v2`, `v3` …). 한 번 쓴 이름은 다시 쓰지 않는다 |
| `model` | VARCHAR(32) NOT NULL | `JudgeModelPricing` 에 있는 모델만 |
| `instructions` | TEXT NOT NULL | 판사 지시문 전문(research R2) |
| `input_usd_per_million` / `output_usd_per_million` | NUMERIC(8,4) NOT NULL | 저장 시점 단가 복사(R15) |
| `origin` | VARCHAR(16) NOT NULL | `LEGACY_IMPORT`(코드에서 옮김) / `DRAFT`(초안에서 만듦) |
| `draft_id` | BIGINT NULL | 만든 초안(`judge_prompt_draft.id`). `DRAFT` 일 때만 |
| `created_by` | BIGINT NULL | 옮겨 온 버전은 NULL |
| `created_at` | TIMESTAMP NOT NULL | |

- 지우지 않는다(spec 예외 상황). 엔티티에 삭제·수정 메서드를 두지 않는다 — 버전의 지시문·모델이 바뀌면 그 버전으로 잰 일치율이 거짓이 된다.
- "초안에 쓴 쌍 목록"은 `draft_id` → `judge_prompt_draft_pair` 로 찾는다.
- 초안 없이 지시문을 직접 써서 후보로 저장하는 경로는 두지 않는다(spec FR-008 은 초안 경로만 정한다). 필요해지면 `origin` 값을 하나 더해 열 수 있다.

## 2. `judge_production_switch` — 운영 판사 전환 기록 (엔티티 `JudgeProductionSwitch`)

| 열 | 타입 | 설명 |
|---|---|---|
| `id` | BIGSERIAL PK | |
| `from_version` | VARCHAR(16) NULL | 처음 줄은 NULL |
| `to_version` | VARCHAR(16) NOT NULL REFERENCES `judge_version` | |
| `switched_by` | BIGINT NULL | 시드 줄은 NULL |
| `switched_at` | TIMESTAMP NOT NULL | |

- **지금 운영 판사 = `id` 가 가장 큰 줄의 `to_version`**. 줄은 추가만 한다.
- 시드: `(NULL → v2, 2026-11-18 00:00, NULL)`.

## 3. `judge_eval_pair` — 사람 라벨 기준 셋 (엔티티 없음, JDBC 조회)

| 열 | 타입 | 설명 |
|---|---|---|
| `dataset` | VARCHAR(64) NOT NULL | `cluster-eval-2026-11` |
| `alert_a` / `alert_b` | BIGINT NOT NULL | `alert_a < alert_b` CHECK |
| `label` | VARCHAR(16) NOT NULL | SAME / DIFF / UNSURE |
| PK | (`dataset`, `alert_a`, `alert_b`) | |

- 272쌍 = SAME 144 · DIFF 81 · UNSURE 47(2026-11-20 파일 기준). 시드는 `backend/evaluation/datasets/cluster-eval-2026-11.json` 에서 만들고, 마이그레이션 머리 주석에 원본 파일·만든 날·개수를 적는다.
- 쓰기 경로가 없다(라벨 불변, spec 가정).

## 4. `judge_agreement_run` — 일치율 측정 (엔티티 `JudgeAgreementRun`)

| 열 | 타입 | 설명 |
|---|---|---|
| `id` | BIGSERIAL PK | |
| `subject_version` | VARCHAR(16) NOT NULL REFERENCES `judge_version` | 잰 버전(후보) |
| `baseline_version` | VARCHAR(16) NULL REFERENCES `judge_version` | 같은 쌍으로 함께 잰 운영 판사. 옮겨 온 측정은 NULL |
| `dataset` | VARCHAR(64) NOT NULL | |
| `origin` | VARCHAR(16) NOT NULL | `LEGACY_IMPORT` / `APP` |
| `status` | VARCHAR(16) NOT NULL | `RUNNING` / `COMPLETED` / `ABORTED` |
| `target_pairs` | INT NOT NULL | 잴 쌍 수 |
| `excluded_unsure` / `excluded_draft` / `excluded_missing_alert` | INT NOT NULL | 이유별 뺀 쌍 수(FR-011) |
| `judged_pairs` | INT NOT NULL | 지금까지 끝난 쌍 수(진행 표시) |
| `subject_same_num` … `subject_diff_den` | INT NULL | 대상 버전 일치율 분자/분모. 완료 때 채움 |
| `subject_judge_unsure` / `subject_format_failures` / `subject_call_failures` | INT NULL | |
| `baseline_same_num` … `baseline_call_failures` | INT NULL | 비교 버전 같은 값들 |
| `prompt_tokens` / `completion_tokens` | BIGINT NOT NULL | 두 버전 합. 쌍마다 누적 |
| `estimated_usd` | NUMERIC(10,4) NULL | 승인 때 보인 예상 비용. 옮겨 온 측정은 NULL |
| `actual_usd` | NUMERIC(10,4) NOT NULL | 토큰 × 각 버전 단가. 쌍마다 누적 |
| `approved_by` | BIGINT NULL | |
| `started_at` / `finished_at` | TIMESTAMP | `finished_at` 은 완료·중단 때 |
| `has_pair_verdicts` | BOOLEAN NOT NULL | 쌍별 판정 행이 있는가(v1 옮겨 온 측정만 false, R4) |

- **부분 UNIQUE 인덱스** `ON judge_agreement_run ((1)) WHERE status = 'RUNNING'` — 진행 중 측정은 하나뿐(FR-014, R10).
- **버전의 공식 일치율** = `subject_version` 이 그 버전이고 `status = COMPLETED` 인 측정 중 `finished_at` 이 가장 늦은 것(R11).
- 상태 전이(엔티티 메서드): `start(...)` → `RUNNING`, `recordPair(tokens, usd)`(진행·비용 누적), `complete(subjectCounts, baselineCounts)` → `COMPLETED`, `abort(now)` → `ABORTED`. `COMPLETED`·`ABORTED` 에서 다른 상태로 가지 않는다.
- 시드: v1(`LEGACY_IMPORT`, 124/142 · 77/80, 2026-11-17, 쌍별 판정 없음), v2(`LEGACY_IMPORT`, 127/141 · 74/81, 판사 UNSURE 3, 형식 실패 0, 호출 실패 0, 프롬프트 340,740 · 완성 453 토큰, 2026-11-18, 쌍별 판정 있음).

## 5. `judge_agreement_run_pair` — 측정의 쌍별 판정

| 열 | 타입 | 설명 |
|---|---|---|
| `id` | BIGSERIAL PK | |
| `run_id` | BIGINT NOT NULL REFERENCES `judge_agreement_run` | |
| `judge_version` | VARCHAR(16) NOT NULL | 대상 또는 비교 버전 |
| `alert_a` / `alert_b` | BIGINT NOT NULL | |
| `human_label` | VARCHAR(16) NOT NULL | SAME / DIFF(측정 시점 라벨 복사) |
| `verdict` | VARCHAR(16) NOT NULL | SAME / DIFF / UNSURE / FORMAT_FAILURE / CALL_FAILURE |
| `prompt_tokens` / `completion_tokens` | INT NOT NULL | 호출 실패는 0 |
| UNIQUE | (`run_id`, `judge_version`, `alert_a`, `alert_b`) | |

- `CALL_FAILURE` 는 `JudgeVerdict` 에 넣지 않고 이 열의 값으로만 둔다 — 판사가 낸 답이 아니라 호출 장애라서다(`JudgeVerdict` javadoc 의 UNSURE/FORMAT_FAILURE 구분과 같은 이유). 집계 때 분모·형식 실패에서 뺀다.
- 시드: v2 측정에 225줄(research R4 복원).

## 6. `judge_prompt_draft` — 개선안 초안 기록 (엔티티 `JudgePromptDraft`)

| 열 | 타입 | 설명 |
|---|---|---|
| `id` | BIGSERIAL PK | |
| `base_version` | VARCHAR(16) NOT NULL REFERENCES `judge_version` | 고친 대상(그때의 운영 판사) |
| `model` | VARCHAR(32) NOT NULL | 초안 LLM 모델(`gpt-4o`) |
| `status` | VARCHAR(16) NOT NULL | `GENERATED` / `SAVED` / `DISCARDED` / `FAILED` |
| `draft_instructions` | TEXT NULL | LLM 이 낸 지시문. 실패면 NULL |
| `rationale` | TEXT NULL | 바꾼 이유 |
| `raw_response` | TEXT NULL | 형식 실패 확인용 원응답 |
| `prompt_tokens` / `completion_tokens` | INT NOT NULL | |
| `estimated_usd` / `actual_usd` | NUMERIC(10,4) NOT NULL | |
| `approved_by` | BIGINT NOT NULL | |
| `created_at` | TIMESTAMP NOT NULL | |
| `resolved_by` / `resolved_at` | BIGINT / TIMESTAMP NULL | 저장하거나 버린 사람·시각 |

- 상태 전이: 호출 성공 → `GENERATED`, 실패 → `FAILED`(끝). `GENERATED` → `SAVED`(후보 저장, `judge_version.draft_id` 연결) 또는 `DISCARDED`. `SAVED`·`DISCARDED`·`FAILED` 에서 다른 상태로 가지 않는다. 초안 하나에서 후보는 하나만 나온다.
- 비용 기록은 어떤 상태에서도 지우지 않는다(FR-009).
- 관리자가 고친 지시문은 초안 행이 아니라 후보 버전 행(`judge_version.instructions`)에 들어간다. 초안 행의 `draft_instructions` 는 LLM 이 낸 그대로 남는다(무엇을 사람이 고쳤는지 비교할 수 있게).

### `judge_prompt_draft_pair` — 초안에 쓴 쌍

| 열 | 타입 | 설명 |
|---|---|---|
| `draft_id` | BIGINT NOT NULL REFERENCES `judge_prompt_draft` | |
| `alert_a` / `alert_b` | BIGINT NOT NULL | |
| `source` | VARCHAR(16) NOT NULL | `PAIR_LABEL`(009 불일치 쌍 라벨) / `EVAL_SET`(272쌍 셋) |
| `human_label` / `judge_verdict` | VARCHAR(16) NOT NULL | 초안에 넣은 값 그대로 |
| PK | (`draft_id`, `alert_a`, `alert_b`) | |

- 같은 쌍이 두 출처에 모두 있으면 한 줄로 두고 `source` 는 `EVAL_SET` 으로 적는다 — 재측정에서 빼야 하는지가 중요한 쪽이 그쪽이다. 두 라벨이 다르면 화면은 둘 다 보인다(spec 예외 상황).

## 7. 계산 값(저장하지 않음)

### 판사가 틀린 쌍 (`JudgeMistakeGrouping`, 순수)

입력: 쌍마다 (출처, 두 알림 요약, 사람 라벨, 판사 판정, 판사 버전, 라벨 기준 시점).

- 들어가는 조건: 사람 라벨 ∈ {SAME, DIFF} 이고 판사 판정 ∈ {SAME, DIFF} 이며 둘이 다름(FR-001).
- 틀린 방향: `HUMAN_SAME_JUDGE_DIFF` / `HUMAN_DIFF_JUDGE_SAME`.
- 재난 유형: research R7.
- 묶음 정렬: 방향(같은 사건 쪽 먼저) → 쌍 수 많은 순 → 유형 이름 순.
- 같은 쌍이 두 출처에 있으면 한 항목에 두 출처 라벨을 함께 싣는다. 어느 출처 라벨로든 판사가 틀렸으면 들어간다.
- 출처 (가): 운영 판사 버전으로 채점된 날의 `clustering_daily_score_pair` ⋈ `clustering_pair_label`, 같은 쌍이 여러 날이면 가장 최근 날 판정(R6). 라벨 기준 시점이 `ClusteringCriteria.VERSION_DATE` 보다 이르면 `staleCriteria = true`(009 와 같은 규칙).
- 출처 (나): 운영 판사의 공식 일치율 측정의 `judge_agreement_run_pair`(대상 버전 행만).

### 재측정 대상 (`MeasurementPairSet`, 순수)

입력: 기준 셋 쌍 목록(라벨 포함), 후보의 초안에 쓴 쌍 목록, 운영 DB 에 없는 알림 id 집합.

- 대상 = 기준 셋 − 사람 UNSURE − 초안에 쓴 쌍 − 알림 없는 쌍. 이유별 개수를 따로 센다(FR-011). 한 쌍이 여러 이유에 걸리면 앞 이유 하나로만 센다(UNSURE → 초안 → 알림 없음 순).
- `approvalKey` = SHA-256(대상 버전 이름 | 비교 버전 이름 | 정렬한 `alert_a:alert_b` 목록) (R8).

### 예상 비용 (`JudgeCostEstimator`, 순수)

- 재측정: Σ쌍 [(조립한 프롬프트 글자 수 × 1.0) × 입력 단가 + 5 × 출력 단가], 대상·비교 버전 각각의 지시문·단가로 계산해 더한다(R9).
- 초안: (초안 입력 글자 수 × 1.0) × 입력 단가 + 4,000 × 출력 단가.

### 전환 가능 여부 (`JudgeSwitchPolicy`, 순수)

- 가능 ⇔ 그 버전에 공식 일치율(완료된 대상 측정)이 있음 ∧ 지금 운영 판사가 아님. 불가능하면 이유(`NOT_MEASURED` / `ALREADY_PRODUCTION`)를 돌려준다(스토리 4 시나리오 4).

## 8. 바뀌는 기존 코드

| 대상 | 변경 |
|---|---|
| `ClusteringJudge` | `PROMPT_VERSION`·`MODEL`·`INSTRUCTIONS` 상수 삭제. `judge(JudgeSpec spec, JudgeInput input)`, `buildPrompt(String instructions, JudgeInput input)`. `agreementOf` 삭제. `JudgeSpec(version, model, instructions)` record 추가 |
| `JudgeVersionCatalog` | 삭제. `Entry.estimateUsd` 식은 `JudgeModelPricing.Price.estimateUsd` 로 옮긴다 |
| `ClusteringDailyScoreService.score` | 시작 때 운영 판사 `JudgeSpec` + 공식 일치율을 한 번 읽어 끝까지 쓴다(R12) |
| `ClusteringDashboardService.judgeVersions` | 카탈로그 대신 `judge_version` + 공식 일치율 + 전환 기록. 응답에 운영 여부·출처·쌍 수·전환 가능 여부 추가 |
| `DisagreementGrading.gradeByVersion`, `ClusteringDashboardMetrics.estimatedUsd` | 카탈로그 정적 호출 대신 버전 목록·단가를 인자로 받는다(순수 클래스 유지) |
| `JudgeAgreementRunner`·`JudgeAgreementReport`·`EvaluationRunTool` | 판사를 운영 판사(또는 `--eval.judge-version`)에서 읽는다(R16) |
| `JudgeAgreementCounter` | 그대로 재사용(화면 재측정 집계도 이것으로) |
