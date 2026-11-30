# 검증 가이드: 판사 개선 순서 자동화

**명세**: [spec.md](spec.md) | **계약**: [contracts/judge-improvement-api.md](contracts/judge-improvement-api.md) | **데이터**: [data-model.md](data-model.md)

유료 단계(4·5)는 **사용자가 그때 명시적으로 "진행해"라고 한 뒤에만** 누른다. Claude 가 대신 누르지 않는다(유료 호출 승인 원칙, 운영 트리거 금지 원칙).

## 0. 준비

```bash
docker compose -f docker-compose.dev.yml up postgres redis
cd backend && ./gradlew test        # 순수 단위 + @IntegrationTest(.env.test)
cd backend && ./gradlew bootRun     # V144~V146 적용
cd frontend && npm run dev          # /admin/clustering, ADMIN 계정으로 로그인
```

## 1. 배포 전 운영 데이터 확인 (읽기 전용, 무료)

맥북 운영 Postgres 에서 SELECT 만 한다.

- 272쌍의 알림이 모두 있는가: 시드 파일의 알림 id 목록으로 `SELECT count(DISTINCT id) FROM disaster_alert WHERE id IN (…)` → 기대값은 파일의 서로 다른 알림 id 수. 모자라면 그 수가 재측정 미리보기의 `missingAlert` 로 나와야 한다.
- 일일 점수 줄 현황 기록: `SELECT score_date, judge_version, agreement_same_num, agreement_same_den, agreement_diff_num, agreement_diff_den FROM clustering_daily_score ORDER BY score_date` — 배포 뒤 같은 쿼리 결과가 한 글자도 다르지 않아야 한다(SC-005).

## 2. 옮긴 값 확인 (SC-006, 무료)

- `GET /judge-versions`: v2 = gpt-4o-mini · 127/141 · 74/81 · 2026-11-18 · `production: true`, v1 = gpt-4o · 124/142 · 77/80 · 2026-11-17. 지금(배포 전) 화면의 판사 버전 이력과 같은 값.
- 일일 점수 표의 날짜별 추정 비용이 배포 전과 같다(단가 복사 확인).
- `GET /judge-production/history`: `null → v2` 한 줄.

## 3. 1단계 정리 (SC-003, 무료)

- `GET /judge-mistakes`: `totalMistakes = 21`, `sources.evalSetPairs = 225`, `sources.pairLabels = 0`(2026-11-20 운영 기준, 그 뒤 라벨이 생겼으면 그만큼 다름).
- 묶음 7개, 손으로 센 값(research R7)과 같아야 한다.
  - 사람 같은 사건·판사 다른 사건: 산불 8, 화재 5, 교통통제 1
  - 사람 다른 사건·판사 같은 사건: 교통통제 3, 산불 2, 수도 1, 호우 1
- 판사 UNSURE 3쌍(12569↔12777 등)은 어느 묶음에도 없다.
- 이 화면을 여는 동안 OpenAI 호출 로그가 0건이다.

## 4. 2단계 초안 (유료 약 $0.07, 사용자 승인 후)

- "개선안 초안 만들기" → 확인 창에 21쌍·예상 비용. **취소** → 초안 기록이 생기지 않고 호출 0건.
- 사용자 승인 뒤 **확인** → 호출 1건. 초안 지시문·달라진 줄·이유·실제 비용이 보인다.
- 문장을 고쳐 `v3`·모델을 골라 저장 → 판사 버전 이력에 v3(전환한 적 없음, 일치율 없음), 운영 판사는 v2 그대로.
- 같은 이름 `v2` 로 저장 시도 → 거부.
- 다른 초안을 하나 더 만들어 버리기 → 후보는 안 생기고 초안 기록·비용은 남는다(이 확인은 유료라 선택).

## 5. 3단계 재측정 (유료 약 $0.1, 사용자 승인 후)

- v3 "일치율 재측정" → 미리보기: 기준 272 · 사람 모르겠음 47 · 초안에 쓴 쌍 21 · 대상 204(초안에 쓴 쌍이 다르면 그만큼 다름), 예상 비용.
- 확인 → 202, 진행 수가 늘어난다. 진행 중에 한 번 더 누르면 거부.
- 끝나면 v3 와 v2 의 같은 사건·다른 사건 일치율이 같은 쌍 집합으로 나란히, 판사 UNSURE·형식 실패·호출 실패가 따로 보인다.
- 끝난 뒤 1절의 일일 점수 쿼리 결과가 그대로이고, v2 의 공식 일치율(127/141 · 74/81)도 그대로다(R11).
- 중단 확인(선택): 진행 중에 백엔드를 재시작 → 측정이 `ABORTED`, 일치율 없음, 비용은 남음, v3 전환 불가.

## 6. 4단계 전환 (무료, 운영 동작이 바뀜 — 사용자가 직접)

- 일치율 없는 후보로 전환 시도 → 버튼 비활성 + "먼저 재측정".
- v3 전환 → 경고 확인 → 전환 기록 `v2 → v3`. 다음 01:00 채점 줄의 `judge_version = v3`, `agreement_*` 가 v3 의 측정값.
- 전환 전 날짜 줄은 1절 쿼리 결과와 같다.
- v2 로 되돌리면 기록 `v3 → v2`, 다음 채점부터 v2.

## 7. 권한 (무료)

- 일반 회원 토큰으로 초안·저장·재측정·전환 → 403, 비로그인 → 401, DB 변화·호출 없음. `@IntegrationTest` 가 같은 내용을 검사한다.

## 8. 명령줄 측정 (평가 사본, 유료라 선택)

- `--eval.judge-agreement` 가 운영 판사(사본의 전환 기록) 버전으로 돌고, 리포트 머리에 그 버전 이름·모델이 찍힌다. `--eval.judge-version=v1` 로 다른 버전을 고를 수 있다.
