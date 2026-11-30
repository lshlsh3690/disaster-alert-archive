# 구현 계획: 판사 개선 순서 자동화

**브랜치**: `feature/judge-improvement-loop` | **날짜**: 2026-11-20 | **명세**: [spec.md](spec.md)

**입력**: `specs/011-judge-improvement-loop/spec.md`의 기능 명세

## 요약

판사를 고치는 4단계(틀린 쌍 정리 → 개선안 초안 → 일치율 재측정 → 운영 판사 전환)를 008/009 관리자 대시보드(`/admin/clustering`)에 붙인다. 가장 큰 변경은 **판사 버전을 코드 상수(`JudgeVersionCatalog`, `ClusteringJudge.PROMPT_VERSION`·`MODEL`·`INSTRUCTIONS`)에서 DB 로 옮기는 것**이다. 그래야 배포 없이 후보를 저장하고 전환할 수 있다. v1·v2 와 272쌍 라벨, v2 의 쌍별 판정 225건은 시드 마이그레이션으로 옮긴다. 쌍별 판정은 2026-11-18 리포트에서 정확히 복원된다(research R4). 그래서 1단계는 배포 직후부터 v2 가 틀린 21쌍을 보여 준다(FR-002 = B).

유료 단계(초안·재측정)는 미리보기 → 지문 확인 두 단계 API 로만 실행되고, 확인 없는 호출 경로가 없다(R8). 재측정은 앱 안 백그라운드에서 돌며, 진행 중 측정은 DB 부분 UNIQUE 인덱스로 하나만 허용한다(R10). 일일 채점은 시작할 때 운영 판사를 한 번 읽어 끝까지 쓴다(R12). 판정·묶음·대상 집합·비용·전환 규칙은 순수 클래스에 둔다. 클러스터링 규칙·운영 이벤트·이미 저장된 일일 점수는 건드리지 않는다.

## 기술 컨텍스트

**언어/버전**: Java 17(Spring Boot 3.4), TypeScript(Next.js 16 App Router)

**주요 의존성**: Spring Web·Security(`@PreAuthorize`)·Data JPA·`@Async`, Spring AI(OpenAI ChatClient, 판사·초안), Flyway, TanStack Query, axios 공용 인스턴스. 새 라이브러리 없음(토큰 수는 글자 수 상한 추정, diff 는 직접 구현 — R9·R17)

**저장소**: PostgreSQL — 새 테이블 `judge_version`, `judge_production_switch`, `judge_eval_pair`, `judge_agreement_run`, `judge_agreement_run_pair`, `judge_prompt_draft`, `judge_prompt_draft_pair`(V144). 시드 V145(272쌍), V146(v1·v2, 측정 2건, v2 쌍별 판정 225건, 전환 1줄). 기존 채점·라벨 테이블은 읽기만

**테스트**: JUnit 5 — 순수 클래스 6개는 단위 테스트, 시드·저장·권한·승인·동시 실행·전환·일일 채점 연동은 `@IntegrationTest`. 판사·초안 LLM 은 테스트에서 목킹(헌법 III). 프론트는 `lineDiff` Jest 단위 테스트 + ui-checker. 모두 Red-Green, Red 는 사용자 확인 뒤 Green

**대상 플랫폼**: 기존 운영(맥북 셀프호스팅 Docker Compose, 앱 1대, Cloudflare Tunnel), 관리자 데스크톱 브라우저

**프로젝트 유형**: web-service(backend + frontend)

**성능 목표**: 1단계 정리는 쌍 수백 규모의 조인 한 번이라 1초 안. 재측정 272쌍 × 2 버전 ≈ 544 호출, 순차로 수 분(v2 225쌍 실측 기준). 초안 1회 호출은 Tunnel 제한 100초 안

**제약사항**: ADMIN 만 쓰기. 유료 호출은 미리보기 지문 확인 후에만. 자동 전환 없음. 일일 채점 비용 상한 없음(2026-11-18 결정). 기존 일일 점수 줄 불변. 동시 재측정 1개

**규모/범위**: 판사 버전 수 개~수십 개, 측정·초안은 손으로 누르는 만큼(주에 몇 번 이하), 기준 셋 272쌍 하나

## 헌법 검사

*Phase 0 전 검사와 Phase 1 설계 후 재검사 결과가 같다.*

| 원칙 | 판정 | 근거 |
|---|---|---|
| I. 가독성과 단순성 | 통과 | 새 라이브러리 없음. 측정은 전용 단일 스레드 실행기 하나, 승인은 저장 없는 지문(R8). 초안 없는 직접 작성 후보, 측정 취소 버튼, 진행률 웹소켓은 두지 않는다 |
| II. 계층형 아키텍처 | 통과 | 기존 `ClusteringAdminController` → 새 service 3개 → repository. 응답 `ApiResponse`, 오류는 새 `ErrorCode` 10개. DTO 는 응답별 1개, 목록은 내부 중첩 |
| III. 검증 가능한 변경 | 통과 | 순수 규칙은 단위 테스트, DB 경계(시드 값, 부분 UNIQUE, 상태 전이)는 `@IntegrationTest`. `ClusteringJudge`·초안 클라이언트는 목으로 바꿔 결정적으로 검증 |
| IV. 정직한 문서화 | 통과 | v2 복원이 리포트와 같다는 것을 실제로 확인한 뒤 적었다(R4). v1 은 복원하지 않는 이유를 남겼다. 운영 알림 존재 여부는 배포 전에 확인할 항목으로 남겼다(quickstart 1) |
| V. 한글 커밋 | 통과 | 단계별 커밋, `commit-message` 스킬 사용 |
| VI. 순수 도메인 규칙 | 통과 | `JudgeMistakeGrouping`, `MeasurementPairSet`, `JudgeCostEstimator`, `JudgeModelPricing`, `JudgePromptDraftParser`, `JudgeSwitchPolicy` 는 JPA·Spring 을 import 하지 않는다. 기존 `DisagreementGrading`·`ClusteringDashboardMetrics` 는 카탈로그 정적 호출 대신 인자를 받도록 바꿔 순수성을 유지한다. 예외: "운영 판사 = 전환 기록 최신 줄", "공식 일치율 = 대상 버전의 최신 완료 측정"은 저장소 쿼리 안에 둔다(조회 조건이라 SQL 이 자연스럽다). 이유를 쿼리 주석에 남긴다 |
| VII. 맥락 경계 | 통과 | 모두 `domain/event` 안이다. 알림은 같은 맥락의 `AssignmentReader` 로 읽고 회원은 id 만 저장한다. 다른 맥락의 리포지토리 주입 없음 |

**008 FR-011 변경**: "쓰기는 사람 라벨 저장만"을 "사람 라벨 저장과 판사 개선 4단계만"으로 고친다(spec FR-023). 헌법 위반이 아니라 008 명세의 범위 조항 갱신이다.

## 설계

### 1. 판사 버전의 DB 이전 (research R1~R3, R15)

- `judge_version` 에 이름·모델·지시문·단가를 두고, 운영 판사는 `judge_production_switch` 최신 줄로 정한다. 공식 일치율은 그 버전이 대상인 최신 완료 측정이다(R11).
- `ClusteringJudge` 는 상태 없는 호출기가 된다. `judge(JudgeSpec, JudgeInput)` 가 `JudgeSpec(version, model, instructions)` 의 지시문과 모델로 부른다. 조립 규칙·답변 형식·온도·`MAX_TOKENS` 는 코드에 남는다(R2).
- `JudgeVersionCatalog` 를 지운다. 단가 식은 `JudgeModelPricing` 으로 옮기고, 카탈로그를 쓰던 5곳(대시보드 service, `DisagreementGrading`, `ClusteringDashboardMetrics`, `JudgeAgreementReport`, `JudgeAgreementRunner`)은 DB 에서 읽은 값을 인자로 받는다.
- 이 이전은 **기능 추가 없이 동작이 같아야 한다**. SC-006 검증 테스트(시드 = 옛 상수)를 먼저 Red 로 세운다.

### 2. 1단계: 판사가 틀린 쌍 정리 (FR-001~005)

- service 가 두 출처를 읽는다(R6). (가) 운영 판사 버전으로 채점된 날의 채점 쌍 ⋈ 009 라벨(같은 쌍은 최신 날), (나) 운영 판사의 공식 측정 쌍별 판정 ⋈ `judge_eval_pair`. 여기에 두 알림 요약을 붙여 `JudgeMistakeGrouping` 에 넘긴다.
- `JudgeMistakeGrouping`(순수): 틀린 쌍 판정, 방향·유형 묶음, 두 출처 합치기, 정렬([data-model.md](data-model.md) 7절).
- 읽기 전용 트랜잭션(`REPEATABLE_READ`, 009 `hardPairGrades` 와 같은 이유: 채점 날짜 행과 쌍 행이 따로 커밋된다).

### 3. 2단계: 개선안 초안 (FR-006~009, R8·R14)

- 미리보기: 1단계 결과 전체를 초안 입력으로 삼아 쌍 수·예상 비용·지문을 낸다.
- 실행: 지문을 다시 계산해 맞으면 초안 LLM(`JudgePromptDraftClient`, Spring AI, `gpt-4o`, JSON 모드)을 한 번 부른다. 응답은 `JudgePromptDraftParser`(순수)가 해석하고, 초안 기록과 초안에 쓴 쌍을 저장한다. 실패해도 기록·비용은 남는다.
- 저장/버림: 엔티티 메서드 `saveAs(version)`·`discard()` 로 상태를 바꾼다. 저장하면 `judge_version` 에 `DRAFT` 후보가 생긴다. 이름 중복은 PK 충돌로도 막히지만, 먼저 조회해 409 를 낸다.
- 초안 프롬프트 문장(작업 지시)은 `JudgePromptDraftClient` 상수로 두고, 판사 입력과 같은 원칙(시스템 배정·설정값 제외)을 javadoc 에 적는다.

### 4. 3단계: 일치율 재측정 (FR-010~015, R9~R11)

- 미리보기: `judge_eval_pair` + 후보의 초안에 쓴 쌍 + 없는 알림으로 `MeasurementPairSet` 을 만든다. 쌍마다 두 버전의 프롬프트를 조립해 `JudgeCostEstimator` 로 비용을 낸다.
- 실행: 지문과 진행 중 여부를 확인하고 `RUNNING` 행을 만든 뒤(부분 UNIQUE 위반 → 409) 커밋하고 202 를 돌려준다. 그다음 `judgeMeasurementExecutor`(단일 스레드, `AsyncConfig` 에 추가)에서 쌍마다 후보 → 운영 순으로 판정한다. 쌍 결과는 짧은 트랜잭션으로 하나씩 저장한다. 끝나면 `JudgeAgreementCounter` 로 두 버전을 집계해 `complete` 한다.
- 시작 시 정리: `ApplicationReadyEvent` 리스너가 남은 `RUNNING` 을 `ABORTED` 로 바꾼다.
- 판정 중 우리 코드 예외(입력 조립 등)는 측정을 `ABORTED` 로 두고 `error` 로그를 남긴다. 판사 호출 예외만 쌍 단위 `CALL_FAILURE` 로 삼킨다(`JudgeAgreementRunner` 와 같은 구분).

### 5. 4단계: 운영 판사 전환 (FR-016~021, R12·R13)

- `JudgeSwitchPolicy`(순수)가 가능 여부와 이유를 낸다. service 는 `acknowledged` 를 확인하고 전환 기록 한 줄을 추가한다.
- `ClusteringDailyScoreService.score` 는 맨 앞에서 운영 판사 `JudgeSpec` 과 공식 일치율을 한 번 읽는다. 이후 같은 값을 쌍 판정과 날짜 행 저장에 쓴다. 이미 저장된 줄은 다시 채점하지 않는다.
- 자동 전환 경로는 없다. 전환 기록을 추가하는 코드는 이 service 메서드 한 곳뿐이다(FR-021). 리뷰 때 `JudgeProductionSwitch` 생성 호출처가 하나인지 확인한다.

### 6. 명령줄 측정 (R16)

- `--eval.judge-agreement` 는 평가 사본의 운영 판사로 잰다. `--eval.judge-version=<이름>` 으로 바꿀 수 있다. 리포트 머리의 버전·모델·단가도 그 버전 값으로 찍는다. `backend/evaluation/README.md` 에 옵션을 더한다.

### 7. 프론트엔드 (`app/admin/clustering`)

- 새 절 "판사 개선"을 판사 버전 이력 위에 둔다. 1단계 묶음 표(펼치면 쌍 상세), 2단계 초안 버튼·확인 창·초안 편집(달라진 줄 표시, `lib/lineDiff.ts`)·저장/버림, 3단계 후보 옆 재측정 버튼·확인 창·진행 폴링·결과 나란히 보기, 4단계 전환 버튼·경고 확인 창·전환 기록.
- 확인 창은 미리보기 응답의 쌍 수·예상 비용·`approvalKey` 를 보여 주고, 확인할 때 그 값을 그대로 보낸다. 409 `JUDGE_APPROVAL_STALE` 이면 "대상이 바뀌었으니 다시 확인"을 띄우고 미리보기를 다시 부른다.
- 판사 버전 이력 표에 운영 여부·출처·측정 쌍 수·"전환한 적 없음"을 더하고, 측정 쌍 수가 다른 버전끼리는 일치율을 바로 비교하지 말라는 안내를 둔다.
- `useMutation` 성공 후 관련 쿼리를 무효화하고, 낙관적 업데이트는 하지 않는다. 쿼리 키는 tuple 이다(팀 컨벤션).

### 8. 하지 않는 것

- 판사 프롬프트 자동 적용·자동 전환, 클러스터링 규칙·임계값 조정, 사람 라벨로 이벤트 합치기·쪼개기, 판사 판정으로 사람 라벨 채우기(FR-021·024·025).
- 승인 없는 유료 호출, 일일 채점 비용 상한, 일일 채점 실행·재실행 버튼(FR-023).
- 후보 버전 삭제·수정, 측정 취소 버튼, 초안 없이 직접 쓴 후보, 기준 셋 편집 화면, 새 기준 셋 추가.
- v1 의 쌍별 판정 복원(R4).

## 프로젝트 구조

### 문서 (이 기능)

```text
specs/011-judge-improvement-loop/
├── spec.md
├── plan.md              # 이 파일
├── research.md          # 결정 기록 R1~R18
├── data-model.md        # 테이블 7개·계산 값·바뀌는 기존 코드
├── quickstart.md        # 검증 시나리오(유료 단계는 사용자 승인 후)
├── contracts/
│   └── judge-improvement-api.md
├── checklists/requirements.md
└── tasks.md             # /speckit-tasks 에서 생성
```

### 소스 코드

```text
backend/src/main/resources/db/migration/
├── V144__create_judge_improvement_tables.sql
├── V145__seed_judge_eval_pair_2026_11.sql
└── V146__seed_judge_versions_v1_v2.sql

backend/src/main/java/com/disaster/alert/alertapi/
├── domain/event/judge/
│   ├── ClusteringJudge.java                 # 상수 삭제, JudgeSpec 으로 호출
│   ├── JudgeSpec.java                       # (version, model, instructions)
│   ├── JudgeModelPricing.java               # 단가표(순수)
│   ├── JudgeMistakeGrouping.java            # 1단계 판정·묶음(순수)
│   ├── MeasurementPairSet.java              # 재측정 대상·제외 이유·지문(순수)
│   ├── JudgeCostEstimator.java              # 예상 비용(순수)
│   ├── JudgePromptDraftParser.java          # 초안 응답 해석(순수)
│   ├── JudgeSwitchPolicy.java               # 전환 가능 여부(순수)
│   ├── JudgePromptDraftClient.java          # 초안 LLM 호출(Spring AI)
│   ├── model/                               # JudgeVersion, JudgeProductionSwitch, JudgeAgreementRun,
│   │                                        # JudgeAgreementRunPair, JudgePromptDraft, JudgePromptDraftPair
│   ├── repository/                          # 위 엔티티 저장소 + JudgeEvalPairReader(JDBC)
│   └── service/
│       ├── JudgeVersionService.java         # 운영 판사·공식 일치율 조회, 후보 저장, 전환
│       ├── JudgeMistakeService.java         # 1단계 정리, 2단계 초안 미리보기·실행·저장·버림
│       ├── JudgeMeasurementService.java     # 3단계 미리보기·승인·조회, 시작 시 중단 처리
│       └── JudgeMeasurementWorker.java      # @Async("judgeMeasurementExecutor") 판정 루프
├── domain/event/judge/JudgeVersionCatalog.java        # 삭제
├── domain/event/service/ClusteringDailyScoreService.java  # 운영 판사 한 번 읽기
├── domain/event/service/ClusteringDashboardService.java   # 판사 버전 이력을 DB 에서
├── domain/event/dashboard/DisagreementGrading.java        # 버전 목록을 인자로
├── domain/event/dashboard/ClusteringDashboardMetrics.java # 단가를 인자로
├── domain/event/evaluation/JudgeAgreementRunner.java      # JudgeSpec 으로 측정
├── domain/event/evaluation/JudgeAgreementReport.java      # 버전 값으로 머리·비용
├── domain/event/evaluation/EvaluationRunTool.java         # --eval.judge-version
├── domain/event/controller/ClusteringAdminController.java # 엔드포인트 12개 추가
├── domain/event/dto/                                      # 요청 4개, 응답 9개
├── domain/common/exception/ErrorCode.java                 # JUDGE_* 10개
└── global/config/AsyncConfig.java                         # judgeMeasurementExecutor

backend/src/test/java/.../domain/event/judge/
├── JudgeMistakeGroupingTest.java · MeasurementPairSetTest.java · JudgeCostEstimatorTest.java
├── JudgePromptDraftParserTest.java · JudgeSwitchPolicyTest.java          # 순수 단위
├── JudgeVersionMigrationTest.java           # @IntegrationTest: 시드 = 옛 상수(SC-006), v2 복원 교차표
├── JudgeImprovementAdminTest.java           # @IntegrationTest: 권한·승인 지문·중복 이름·전환
├── JudgeMeasurementServiceTest.java         # @IntegrationTest: 동시 1개·중단·호출 실패·운영 불변(판사 목킹)
└── ClusteringJudgeTest.java                 # 지시문 인자로 조립(기존 테스트 수정)
backend/src/test/resources/judge/v2-instructions.txt  # 옮긴 날의 지시문 박제(R3)

frontend/src/
├── api/clusteringAdminApi.ts                # 함수·타입 추가
├── lib/lineDiff.ts (+ lineDiff.test.ts)     # 줄 단위 LCS
├── lib/queries/useClusteringAdmin.ts        # 정리·미리보기·측정·전환 기록 훅
├── lib/mutations/useJudgeImprovement.ts     # 초안·저장·버림·재측정·전환
└── app/admin/clustering/_judgeImprovement.tsx + page.tsx  # "판사 개선" 절
```

**구조 결정**: 판사는 일일 채점(event 맥락)의 측정기라 `domain/event/judge` 아래에 둔다. 조회만 하는 008 `ClusteringDashboardService` 는 읽기 전용으로 남기고, 쓰기가 있는 판사 개선은 새 service 로 나눈다. `_sections.tsx` 는 이미 509줄이라 새 절은 별도 파일로 둔다.

## 구현 순서

| 단계 | 내용 | 승인 지점 |
|---|---|---|
| 1 | 판사 버전 DB 이전 — V144 스키마 + V146 시드 + `JudgeSpec` 뼈대, `JudgeVersionMigrationTest`(시드 = 옛 상수, v2 복원 교차표) Red | **사용자 Red 확인** |
| 2 | 1의 Green: 카탈로그·상수 삭제, 사용처 5곳 + 일일 채점·명령줄 측정이 DB 판사를 읽음. 기존 테스트 전부 통과(동작 불변) | 코드 리뷰(100줄 이상) |
| 3 | 순수 클래스 6개 Red(`JudgeMistakeGrouping`·`MeasurementPairSet`·`JudgeCostEstimator`·`JudgeModelPricing`·`JudgePromptDraftParser`·`JudgeSwitchPolicy`) | **사용자 Red 확인** |
| 4 | 3의 Green | — |
| 5 | V145 시드 + 1단계 정리·전환 통합 테스트 Red(권한, 21쌍 7묶음, 전환 조건, 일일 채점이 전환 후 새 버전 기록) | **사용자 Red 확인** |
| 6 | 5의 Green(무료 경로: 정리·후보 이력·전환) | 코드 리뷰 |
| 7 | 초안·재측정 통합 테스트 Red(LLM 목킹: 지문 불일치 거부, 1회 호출, 동시 1개, 중단, 호출 실패 분모 제외, 운영 판사·일일 점수 불변) | **사용자 Red 확인** |
| 8 | 7의 Green(유료 경로) | 코드 리뷰 |
| 9 | 프론트 "판사 개선" 절 + `lineDiff` (Red → 사용자 확인 → Green), ui-checker | **사용자 Red 확인** |
| 10 | 008 spec FR-011 갱신, `backend/evaluation/README.md`, 006 plan.md 의 판사 버전 올리는 순서(코드 상수 → 관리자 화면) 갱신, CLAUDE.md 운영 검증 문단에 "판사 버전·전환은 011" 한 줄 | — |
| 11 | 배포 전 운영 읽기 전용 확인(quickstart 1) → 배포 → quickstart 2·3(무료) | 사용자 확인 |
| 12 | 초안·재측정 첫 실행(quickstart 4·5) | **사용자가 그때 명시 승인** |

1~2 단계만 먼저 내도 운영 동작은 그대로다(판사 v2, 일치율 같음). 위험이 큰 이전을 기능 추가와 분리하려는 순서다. 마이그레이션 번호 V144~V146 은 2026-11-20 기준 다른 브랜치에서 쓰지 않는다. 010(뉴스 크롤링)이 먼저 머지되면 번호를 다시 확인한다.
