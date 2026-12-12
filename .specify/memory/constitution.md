<!--
Sync Impact Report (최신 개정. 개정 이력 전체는 파일 맨 아래 절들에 누적)
- Version change: 1.6.0 → 1.6.1
- Modified principles: 없음
- Modified sections: 없음(개정 보고서만 추가 — 문서의 Redis 안내 정리를 마쳤다)
- Added sections: 없음
- Removed sections: 없음
- Templates requiring updates: 없음
- Related guidance updated: 없음
- Historical references: 아래 과거 개정 이력은 당시 기록으로 보존
- Follow-up TODOs: 없음
-->

# Disaster Alert Archive Constitution

## Core Principles

### I. 가독성과 단순성 우선 (Readability & Simplicity First)
메서드는 30~50줄 이내를 지향하며, 필요 이상의 추상화나 불필요한 라이브러리 도입을
금지한다. 세 줄의 비슷한 코드가 섣부른 공통화보다 낫다. 존재하지 않는 미래 요구사항을
가정한 설계(YAGNI 위반)를 만들지 않는다.
**근거**: `CLAUDE.md` "팀 컨벤션" 절에 적힌 팀 규칙이며, 여러 세션에 걸쳐 일관되게
적용되어 왔다.

### II. 계층형 아키텍처 준수 (Layered Architecture)
백엔드는 controller → service → repository 계층을 따르며, 계층을 건너뛰는 직접 호출을
금지한다. 모든 API 응답은 공용 `ApiResponse`/`ApiErrorResponse` 포맷을 사용하고, 예외는
`CustomException` + `ErrorCode`로만 던진다. DTO는 응답 형태별 1개 타입으로 구성하며 리스트는
별도 타입이 아닌 내부 필드로 포함한다. 프론트엔드는 Next.js App Router 구조를 따르고, React
Query 키는 tuple로 구성한다.
**근거**: `CLAUDE.md`에 문서화된 기존 아키텍처 규약이며, 일관성 없는
계층 구조는 유지보수 비용을 급격히 높인다.

### III. 검증 가능한 변경 (Test-Verified Changes)
비즈니스 로직(같은 사건 판정, 쿨다운 판정, 클러스터링 임계값 로직 등)은 외부 의존성(DB, LLM
API)을 목킹한 단위 테스트로 우선 검증한다. DB 경계를 실제로 검증해야 하는 부분은 로컬/CI
모두 동일한 방식(도커 컨테이너로 띄운 Postgres, `.env.test` 설정)으로 통합 테스트한다. 외부
AI API 호출(임베딩 등)은 테스트에서 실제 호출 대신 고정된 픽스처 벡터를 사용해 결정적으로
검증한다. Docker 이미지 빌드 단계(`docker build`)는 네트워크가 격리되어 있으므로 테스트를
실행하지 않으며, 테스트는 항상 빌드 이전의 별도 CI 단계에서 수행한다.
**근거**: 현재 자동화 테스트 커버리지가 낮고(`docs/TEST_CASE.md` 참고), 상당 부분이 DB에
의존하는 통합 테스트라 목킹과 실제 검증을 구분하지 않으면 느리고 불안정한 테스트로 귀결된다.

### IV. 정직한 문서화 (Verified Documentation)
`docs/` 이하의 설계 문서(PRD, TRD, REQUIREMENTS, API_SPEC, DATA_MODEL, COMPONENT_SPEC,
TEST_CASE)는 반드시 실제 코드(엔티티, 컨트롤러, 마이그레이션, 컴포넌트)를 직접 확인한 뒤
작성하며, 확인되지 않은 내용을 추측으로 채우지 않는다. 미구현 기능, 알려진 결함, 고아
코드를 발견하면 숨기지 않고 문서에 이슈로 남긴다.
**근거**: 이번 세션에서 관리자 API 인증 누락, 매핑되지 않은 `embedding` 컬럼, 고아
컴포넌트 등 문서화 과정에서 실제 결함을 다수 발견했다 — 문서가 코드와 어긋나면 그 가치를
잃는다.

### V. 한글 커밋 컨벤션 (Korean Commit Convention)
커밋 메시지와 PR 제목/본문은 항상 한글로, `type(scope): 한글 설명` 형식(Conventional
Commits)을 따른다. `type`은 `feat`/`fix`/`chore`/`docs`/`refactor`/`test`/`ci` 등을 사용하고,
`scope`는 도메인/모듈명을 쓰되 애매하면 생략한다.
**근거**: 기존 커밋 히스토리(`git log`)가 이 컨벤션을 따르고 있으며, 팀이 명시적으로
확인한 규칙이다(`.agents/skills/commit-message`, `.agents/skills/pr-message` 참고).

### VI. 도메인 규칙은 순수 클래스로 (Pure Domain Rules)
판정·계산 규칙(같은 사건 판정, 쿨다운, 표기 추출 등)은 JPA·Spring 을 import 하지 않는
클래스에 둔다(MUST). DB나 외부에서 오는 데이터는 생성자나 메서드 인자로 받는다. service 는
조회·저장·외부 호출의 순서만 조율하고 규칙 자체를 담지 않는다(SHOULD — 규칙이 SQL 안에서
실행돼야 하는 경우, 예: pgvector 거리 검색·목록 필터는 예외이며 그 이유를 주석으로 남긴다).
외부 연동 포트(인터페이스)는 실제 교체가 일어날 때 도입한다. 단, 크롤링처럼 같은 역할의
연동 대상이 둘 이상이 되는 경계에는 처음부터 포트를 둔다. 도메인 모델과 JPA 엔티티를 분리하는
헥사고날 전면 전환은 하지 않는다 — `@Entity` 클래스가 도메인 모델을 겸하고 상태 변경은 엔티티
메서드로 한다(원칙 II).
**근거**: `DisasterCooldown`·`MissingPersonIdentity`·`AnimalIdentity`·`AlertPlaceFacts`(시군구 표를
생성자로 받음)가 이미 이 방식으로 Spring 컨텍스트 없이 단위 테스트된다. 반대로 규칙과 조율이
섞인 `EventClusteringService`(1,067줄, 2026-11-18 기준)가 가장 고치기 어렵다. 도메인 모델/엔티티
분리는 엔티티마다 클래스·변환기를 두 배로 만들지만, 효과가 큰 규칙은 이미 순수 클래스로 떼어
두었고 남은 규칙 다수는 SQL 안에 있어야 해 분리 이득이 작다.

### VII. 맥락 경계 (Context Boundaries)
새 코드는 다른 bounded context(`domain/*` 패키지)의 리포지토리를 직접 주입하지 않고 그 맥락의
service 를 거친다(MUST). 맥락을 넘는 참조는 JPA 객체 연관(`@ManyToOne` 등) 대신 ID 로
한다(MUST). 같은 맥락 안에서는 객체 참조를 허용한다. 기존 위반(2026-11-18 집계: 맥락 간 JPA
연관 18건, 맥락 간 리포지토리 주입 12건)은 그 코드를 만질 때 정리하며 일괄 이전하지 않는다.
**근거**: 크롤러 분리 등 향후 서비스 분리(MSA) 때 끊어야 할 지점은 계층 구조가 아니라 맥락
사이의 직접 결합이다. 모놀리스 안에서 경계를 먼저 지켜 두면 자를 선이 미리 드러나고, 서비스를
나누지 않더라도 손해가 없다(모듈러 모놀리스).

## 기술 스택 제약

- 백엔드: Spring Boot 3.x + JPA/QueryDSL + PostgreSQL(pgvector) + Flyway. 스키마 변경은
  반드시 새 Flyway 마이그레이션 파일로 관리하며 이미 적용된 파일은 수정하지 않는다.
- 프론트엔드: Next.js(App Router) + TypeScript + TailwindCSS + React Query + Zustand.
- AI/임베딩: 채팅은 Spring AI 경유 OpenAI 정식 API. 임베딩은 Spring AI 의 OpenAI 호환 규격으로
  자체 llama.cpp 서버(Qwen3-Embedding-0.6B, 1024차원)를 부른다. 임베딩 차원과 모델을 변경할
  때는 기존 임베딩 데이터 마이그레이션 계획을 함께 세운다.
- 인프라: Docker Compose 기반 로컬/운영 환경. 로컬 개발은 Postgres만 컨테이너로
  띄우고 백엔드/프론트엔드는 직접 실행하는 것을 기본으로 한다.

## 개발 워크플로우

- 모든 작업은 `develop`에서 분기한 브랜치에서 진행하고, PR의 base는 항상 `develop`으로
  고정한다(`main`으로의 직접 PR은 예외적 승인 없이 만들지 않는다).
- 브랜치명은 성격에 따라 `feature/`, `fix/`, `chore/`, `docs/`, `ci/` 접두사를 사용한다.
- 커밋/PR 생성은 사용자가 명시적으로 요청했을 때만 수행하며, 민감 파일(`.env`,
  `credentials.json`, `firebase-service-account.json` 등)은 절대 커밋하지 않는다.
- 원격 브랜치는 PR이 머지되면 정리 대상이며, 머지되지 않은 브랜치를 삭제하기 전에는
  반드시 unmerged 커밋 여부를 확인하고 사용자에게 확인받는다.

## Governance

이 헌법은 다른 임시 관행보다 우선한다. 개정은 PR을 통해 제안하고, 변경 사유와 영향받는
템플릿/문서 목록을 Sync Impact Report로 남긴 뒤 병합한다. 버전은 시맨틱 버저닝을 따른다:
MAJOR는 기존 원칙의 하위 호환 불가능한 제거/재정의, MINOR는 원칙 추가나 실질적 확장,
PATCH는 표현 수정이나 오탈자 교정에 해당한다. 코드 리뷰(및 CodeRabbit 자동 리뷰)는 이
원칙들과의 정합성을 확인해야 하며, 원칙을 벗어난 복잡성은 반드시 근거를 문서화해야 한다.
런타임 개발 가이드는 `CLAUDE.md`를 따른다.

**Version**: 1.6.1 | **Ratified**: 2026-07-03 | **Last Amended**: 2026-12-12

---

## Sync Impact Report — 1.0.0 → 1.1.0 (2026-08-12)

**변경 사유**: 사용자가 2026-08-12에 `test-writer` agent의 테스트 커밋을 상설 승인했다.
기존 "커밋은 명시적 요청 시에만" 조항과 정면으로 충돌해, CodeRabbit 자동 리뷰(PR #241)가
이 모순을 지적했다. 사용자 지시가 우선하므로 조항을 되돌리는 대신 헌법에 예외를 명시한다.

**버전**: MINOR — 기존 원칙을 제거·재정의하지 않고 한정된 예외를 추가한 실질적 확장.

**변경 내용**: "개발 워크플로우" 절의 커밋/PR 조항에 `test-writer` 예외를 하위 항목으로 추가.
예외 범위를 커밋까지로 못 박고, push·다른 agent·메인 에이전트로 확대되지 않음을 명시.

**영향받는 문서**:

| 문서 | 상태 |
|---|---|
| `.claude/agents/test-writer.md` | 이미 반영됨 (절차 3, "하지 않는 것") |
| `CLAUDE.md` | 이미 반영됨 (Red-Green 절의 예외 문구) |
| `.claude/skills/commit-message/SKILL.md` | **미반영** — "커밋은 명시적 요청 시에만"이 그대로. test-writer 가 이 스킬을 호출하므로 agent 정의가 우선한다고 명시돼 있으나, 스킬 자체에는 예외가 없다 |
| `.claude/agents/green-implementer.md` | 해당 없음 (커밋 권한 없음, 명시적 요청 필요) |

---

## Sync Impact Report — 1.1.0 → 1.2.0 (2026-11-18)

**변경 사유**: 기록관(`specs/007-disaster-archive`) 착수 전, 사용자가 도메인 규칙 변화와 향후
크롤링·서비스 분리(MSA)에 대비한 구조를 검토했다. 헥사고날 전면 전환 대신 (VI) 규칙을 순수
클래스로 두는 원칙과 (VII) 맥락 경계 원칙을 명문화하기로 2026-11-18 사용자가 승인했다.

**버전**: MINOR — 기존 원칙 I~V 를 제거·재정의하지 않고 원칙 2개를 추가한 실질적 확장.
원칙 II(controller → service → repository)는 그대로 유지한다.

**검토 근거(2026-11-18 집계)**:
- 이미 순수 클래스인 규칙: `DisasterCooldown`, `MissingPersonIdentity`, `AnimalIdentity`, `AlertPlaceFacts`
- 규칙과 조율이 섞인 곳: `EventClusteringService` 1,067줄, `DisasterAlertService` 874줄
- SQL 안의 규칙: `DisasterEventRepository` 네이티브 쿼리 13개(쿨다운 진행 중 판정은 `DisasterEvent.isActive()` 와 SQL 두 곳에 있음)
- 외부 연동 포트: 거의 없음(Spring AI 직접 사용 5곳). 번역 DeepL→OpenAI 교체(`73a9a749`)는 20개 파일·문서 포함
- 맥락 간 결합: JPA 연관 18건, 리포지토리 주입 12건

**함께 정리한 낡은 표기(규칙 내용 불변)**:
- 원칙 I·II 근거의 `prompts/PROMPTS.md` 출처 삭제 — `.gitignore` 의 `**/PROMPTS.md`(2025-10-05 `0d4ea216`)로
  커밋된 적이 없는 로컬 전용 파일이며 git 이력·디스크 어디에도 없다. 출처를 `CLAUDE.md` "팀 컨벤션" 절로 바꿨다.
- 원칙 III 예시의 "위험도 계산"(2026-11-05 기능 삭제)을 "같은 사건 판정"으로 교체.

**기각한 대안**: 헥사고날 전면 전환(도메인 모델/JPA 엔티티 분리, 패키지 재배치) — 엔티티마다
클래스·변환기가 두 배가 되고 헌법 II 의 MAJOR 개정이 필요하며, 맥락 간 결합 30곳은 그대로 남는다.

**영향받는 문서**:

| 문서 | 상태 |
|---|---|
| `.specify/templates/plan-template.md` | 수정 불필요 (헌법 검사 절이 범용 게이트 문구) |
| `.specify/templates/spec-template.md`, `tasks-template.md` | 수정 불필요 (원칙 참조 없음) |
| `CLAUDE.md` | 반영 (팀 컨벤션 절) |
| `.claude/agents/code-reviewer.md` | 반영 (백엔드 체크리스트) |
| `specs/007-disaster-archive/plan.md` | 반영 (헌법 검사 표, 소스 구조) |

## Sync Impact Report — 1.2.0 → 1.2.1 (2026-11-24)

**사유**: 스킬 원본을 `.agents/skills`에서 직접 읽는 구조에 맞춰 원칙 V의 현재 참조 경로를 정정한다. `.claude/skills` 연결 생성 절차는 제거한다.

**버전**: PATCH — 원칙·권한·커밋 승인 범위는 바꾸지 않고 참조 경로만 고친다.

**영향**: `CLAUDE.md`, `AGENTS.md`, `.codex/README.md`의 사용 안내를 함께 갱신한다. 명세·계획·태스크 템플릿 구조는 그대로이며, 기존 개정 이력은 당시 기록으로 보존한다.

## Sync Impact Report — 1.2.1 → 1.3.0 (2026-11-26)

**사유**: 사용자가 TDD 커밋 방식을 다시 정했다 — 검사를 맡길 때는 커밋하지 않고 스테이징 상태로 두고, 다음 단계로 진행할 때
직전 단계를 커밋한 뒤 새 변경을 스테이징해 다시 검사를 받는다. Red 를 시작하기 전에도 먼저 커밋한다. 2026-08-12 의 "RED 는
되묻지 않고 바로 커밋" 상설 승인은 이 규칙으로 대체된다. 같은 날 앞서 나온 "Red·Green 모두 스테이징만"·"Green 은 커밋"
지시를 하나로 정리한 것이다.

**버전**: MINOR — 원칙 I~VII 는 그대로이고, 개발 워크플로우의 커밋 승인 예외를 다시 정의한 실질적 변경.

**영향**: `CLAUDE.md` 팀 컨벤션의 Red-Green 절과 `.claude/agents/tdd-developer.md` 의 RED·GREEN 커밋 절을 같은 규칙으로 고친다.

## Sync Impact Report — 1.3.0 → 1.4.0 (2026-11-29)

**사유**: 사용자가 앞으로 pstack 방식으로 작업하기로 하고 `tdd-developer` agent 와 Red 사용자 확인·단계별 커밋 규칙을
폐지했다. 커밋은 TDD 작업도 "사용자가 명시적으로 요청했을 때만" 이라는 기본 조항을 따른다.

**버전**: MINOR — 원칙 I~VII 는 그대로이고(원칙 III 의 검증 요구 유지), 개발 워크플로우의 커밋 승인 예외를 없앴다.

**영향**: `CLAUDE.md`, `AGENTS.md`, `.codex/README.md`·동기화 스크립트를 고치고 `.claude/agents/tdd-developer.md`,
`.codex/agents/tdd-developer.toml` 을 삭제한다. 기존 명세의 tasks 에 적힌 `tdd-developer` 언급은 당시 기록이다.
남은 작업을 이어갈 때는 그 호출 지시를 따르지 않고 pstack 방식으로 진행한다.

## Sync Impact Report — 1.4.0 → 1.5.0 (2026-12-06)

**사유**: 임베딩 모델을 OpenAI 에서 자체 llama.cpp 서버의 Qwen3-Embedding-0.6B 로 바꾸기로 했다
(`specs/012-embedding-model-selection/decision.md`).

**버전**: MINOR — 원칙 I~VII 는 그대로이고, 기술 스택 제약의 임베딩 구성을 다시 정했다.

**영향**: `specs/015-embedding-qwen-switch/plan.md` 의 단계대로 코드·설정을 바꾼다. 그 전환 PR 에서 `CLAUDE.md` 를 함께 고친다.

## Sync Impact Report — 1.5.0 → 1.5.1 (2026-12-11)

**사유**: 2026-12-08 에 임베딩 전환(`specs/015-embedding-qwen-switch/plan.md` P5)을 배포해, "전환 전까지 코드는
OpenAI 임베딩을 쓴다"는 문장이 사실과 달라졌다.

**버전**: PATCH — 원칙과 임베딩 구성은 그대로이고 지난 상태를 적은 문장만 지웠다.

**영향**: 없음.

## Sync Impact Report — 1.5.1 → 1.6.0 (2026-12-12)

**사유**: 2026-12-08 에 Redis 를 제거했다(Refresh Token 은 Postgres, 이메일 인증 코드·`/stats` 캐시는 JVM 메모리).
기술 스택 제약이 아직 Redis 를 쓰는 것처럼 적혀 있었다.

**버전**: MINOR — 원칙 I~VII 는 그대로이고, 기술 스택 제약에서 Redis 를 뺐다. 1.4.0 → 1.5.0 이 스택 구성 변경을
MINOR 로 기록한 것과 맞춘다.

**영향**: 없는 `redis` 서비스를 띄우라고 안내하던 두 곳(`specs/007-disaster-archive/quickstart.md`,
`docs/runbooks/ec2-to-macbook-migration.md` 의 기동 명령)을 이 개정에서 함께 고쳤다.

**후속 정리(미해결)**: 같은 `up postgres redis` 명령이 `specs/008-clustering-admin-dashboard/quickstart.md`,
`specs/009-clustering-pair-labeling/quickstart.md`, `specs/014-judge-agreement-db/quickstart.md` 에 남아 있다.
`docs/PERF_*.md` 3개는 Redis 로 잰 당시 측정 기록이라 보존한다.

## Sync Impact Report — 1.6.0 → 1.6.1 (2026-12-12)

**사유**: 1.6.0 이 후속 정리로 남긴 `redis` 안내를 문서 전체에서 정리했다.

**버전**: PATCH — 원칙과 기술 스택 제약은 그대로이고 개정 보고서만 더한다.

**영향**: 지금 따라 하면 실패하던 명령(`specs/008·009·014` quickstart, `docs/PERF_NOTIFICATION_FANOUT.md`·`PERF_TRANSLATION_COALESCING.md` 재현 명령, 런북, `loadtest/README`)과 현재 구성을
적은 문장을 고쳤다. 측정 당시 기록(`docs/PERF_STATS_API.md`, `backend/loadtest/`)은 결과를 그대로 두고 Redis 제거 안내를 달았다.
