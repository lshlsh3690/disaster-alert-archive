# 구현 계획: 번역 파이프라인 (Translation Pipeline)

**브랜치**: `005-translation-pipeline` | **날짜**: 2026-08-10 | **명세**: [spec.md](./spec.md)

**입력**: `/specs/005-translation-pipeline/spec.md`의 기능 명세

**참고**: 이 문서 역시 as-built 문서화다 — 앞으로 구현할 계획이 아니라, `global/translation/*`와 그 소비처가 **실제로 어떻게 구성되어 있는지**를 기록한다. "헌법 검사"는 사후 감사(audit)로 읽어야 한다.

## 요약

번역 파이프라인은 재난문자 본문(`message`)·재난 유형(`disasterType`)·이벤트 제목(`event_title`) 세 필드를 EN/JA/ZH로 번역해 DB에 캐시하는 서브시스템이다. 번역 실행 시점은 **세 갈래**로 나뉜다 — 수집 스케줄러가 새 알림마다 전 언어를 미리 번역하는 비동기 경로, 상세 조회가 캐시 미스를 그 자리에서 메우는 동기 단건 경로, 목록/검색이 페이지 내 미번역분만 메우는 동기 일괄 경로. 엔진은 2026-08-09에 DeepL에서 OpenAI로 교체되었고, 번역 모델은 `gpt-6-luna` 다(`reasoning_effort` `none`. LLM 판정은 `gpt-4o-mini` 유지, 임베딩은 llama.cpp. 2026-12-26 에 종료 예정인 `gpt-4o` 에서 바꿨다. 아래 "후속(2026-12-26)" 절 참고). 호출은 `temperature 0`으로 결정성을 요청하지만 그것이 출력 재현성을 보장하지는 않는다 — 같은 원문에 같은 번역이 나오는 것은 결과를 DB에 캐시해 재호출하지 않기 때문이다.

이 문서의 핵심 산출물은 두 가지다. (1) 세 트리거 경로의 **트랜잭션 경계**를 명시하는 것 — 최초 문서화(2026-08-10) 시점에는 lazy 번역이 호출부 `@Transactional`에 합류하는 구조였고, 그것이 저장부의 `save()`(지연 flush)와 맞물려 동시 요청 시 원문 폴백이 실패하고 HTTP 500이 나는 결함을 만들었다. **2026-09에 저장을 UPSERT로 막았고, 2026-11에 그 방식을 앱 레벨 요청 병합(single-flight)+안쪽 재확인으로 대체했다**(아래 "트리거 경로와 트랜잭션 경계", `미해결 항목` #1 참고) — 이제 같은 키 동시 요청에서 번역·저장 작업이 한 번만 실행된다. 요청 병합이 성립하려면 저장이 즉시 커밋돼야 하므로, 2026-11-04 에 번역을 부르는 세 경로의 호출부 `@Transactional`을 모두 걷었다. (2) **법정동 명칭 번역이 이 파이프라인의 대상이 아니라는 경계**를 못박는 것 — `docs/PRD.md`·`docs/TRD.md`가 두 경로를 하나로 서술해 온 것이 이 문서화의 직접적 동기다.

## 기술 컨텍스트

**언어/버전**: 백엔드 Java 17 / Spring Boot 3.x

**주요 의존성**: Spring AI 1.0.0(`spring-ai-starter-model-openai`, `ChatClient`), Spring Data JPA, Spring `@Async`(`ThreadPoolTaskExecutor`), Flyway

**저장소**: PostgreSQL — `disaster_alert_translation`(V3), `disaster_event_translation`(V40). 둘 다 `(원본 ID, language_code)` 복합 PK의 캐시 테이블이다.

**테스트**: 두 종류. 길이 가드는 순수 JUnit 단위 테스트(`OpenAiTranslationClientTest`, Spring 컨텍스트·네트워크 불필요), 실제 번역 품질은 실제 OpenAI를 호출하는 통합 테스트(`OpenAiTranslationClientRealApiTest`, `@IntegrationTest` + `@Tag("realApi")`, 고정 원문 1건 × 지원 언어 3개, 기본 `test` 에서 제외). 후자는 헌법 원칙 III과 충돌한다(아래 헌법 검사 참고).

**대상 플랫폼**: 웹(Spring Boot REST API). 번역 결과는 `?lang=` 쿼리 파라미터로 요청한 클라이언트에 응답 DTO 필드로 전달된다.

**성능 목표**: 코드/설정에 명시된 목표 없음 (spec.md SC-002 참고). 목록 lazy 번역의 순차 호출 횟수 상한이나 타임아웃도 없다.

**제약사항**: OpenAI 자격증명(`spring.ai.openai.api-key`)을 임베딩·LLM 판정과 공유한다. 번역 트래픽이 그 두 기능의 쿼터·요금에 함께 반영된다.

**규모/범위**: 알림 1건당 최대 2회 번역 호출(본문 + 유형) × 3개 언어 = 최대 6회. 수집 스케줄러는 1분 주기(`@Scheduled(cron = "0 * * * * *")`).

## 헌법 검사

*게이트: Phase 0 research 이전에 통과해야 함. Phase 1 design 이후 재검사.*

이 서브시스템은 이미 구현되어 운영 중이므로, 아래는 "게이트 통과 여부"가 아니라 **현재 코드가 각 원칙을 실제로 지키고 있는지에 대한 사후 감사**다.

- **원칙 I (가독성과 단순성 우선) — 대체로 준수, 이원화 1건.**
  `TranslationService`와 `EventTranslationService`는 동일한 3메서드 패턴(`translateAndSaveAsync`는 alert 쪽만 / `ensureTranslated` / `ensureTranslatedBatch` + private `translateAndSaveInternal`)을 의도적으로 복제한 구조다. `EventTranslationService` 클래스 주석이 "alert `TranslationService` 패턴 복제(제목만)"라고 그 의도를 명시하고 있어(`domain/event/service/EventTranslationService.java:21`), "세 줄의 비슷한 코드가 섣부른 공통화보다 낫다"는 원칙 문구에 부합한다. 각 메서드도 30~50줄 이내다.
  다만 **지원 언어 정의가 두 곳으로 갈라져 있다**: `SupportedLanguage` enum(`global/translation/SupportedLanguage.java:43-45`)과 `OpenAiTranslationClient.LANGUAGE_NAMES` 맵(`global/translation/OpenAiTranslationClient.java:96-100`). enum 에만 추가하고 맵을 빠뜨리면 컴파일이 아니라 **런타임 `IllegalArgumentException`**으로 드러난다(`OpenAiTranslationClient.java:113-116`). 004에서 지적한 "중앙화되지 않은 파생 로직이 드리프트를 만든다"와 같은 유형의 위험이다.
  2026-08-11 에 enum 주석이 "이 enum에만 항목을 추가하면 된다"고 잘못 안내하던 것을 고쳐, 함께 손봐야 할 곳(맵·법정동 시드·프론트엔드 세 곳)을 열거하도록 바꿨다(`SupportedLanguage.java:22-37`). 오해를 줄였을 뿐 이원화는 남아 있으므로 아래 권고는 유효하다.
  - **권고(문서화 목적, 이번 범위 아님)**: 언어명을 `SupportedLanguage`의 필드로 올리고 `LANGUAGE_NAMES`를 제거한다. `translate()` 시그니처를 `String targetLang` 대신 `SupportedLanguage`로 바꾸면 호출부 2곳(`TranslationService.java:156,161`, `EventTranslationService.java:133`)이 이미 enum을 들고 있으므로 변경 비용이 낮고, 예외 경로 자체가 사라진다.

- **원칙 II (계층형 아키텍처 준수) — 부분 위반 2건, 둘 다 영향은 제한적.**
  1. **예외 규약 위반(확인됨).** `OpenAiTranslationClient`가 `CustomException` + `ErrorCode`가 아니라 raw `IllegalArgumentException`/`IllegalStateException`을 던진다(`OpenAiTranslationClient.java:115,125,130`). 헌법 원칙 II는 "예외는 `CustomException` + `ErrorCode`로만 던진다"고 규정한다.
     **다만 실제 영향은 없다**: 이 예외들은 전부 호출 측에서 잡힌다 — `TranslationService.translateAndSaveInternal`이 broad `catch`로 로그를 남기고 재던지면(`global/translation/TranslationService.java:175-178`), 그 상위 세 진입점이 모두 삼킨다(`TranslationService.java:58-63,82-87,129-133`). 이벤트 쪽도 동일하다(`EventTranslationService.java:63-68,88-94`). 따라서 이 예외가 `GlobalExceptionHandler`에 도달해 임의 형식의 에러 바디를 만드는 경로는 **존재하지 않는다**. `ErrorCode`는 API 응답 포맷을 위한 규약인데 여기는 내부 제어 흐름이므로, 규약의 문언에는 어긋나지만 규약이 방지하려는 문제(비표준 에러 응답)는 발생하지 않는다.
  2. **패키지 배치 비대칭(확인됨).** 재난문자 번역은 `global/translation/TranslationService`에 있으면서 `domain/disasteralert`의 엔티티·리포지토리를 직접 임포트한다(`TranslationService.java:3-6`) — `global` → `domain` 방향 의존이다. 반면 이벤트 제목 번역은 `domain/event/service/EventTranslationService`에 있어 `domain` → `global` 방향으로 정상이다. 같은 성격의 두 서비스가 서로 반대 방향의 의존을 갖는다. `controller → service → repository` 계층 자체를 건너뛰지는 않으므로 헌법 문언의 직접 위반은 아니지만, `global`이 특정 도메인을 아는 구조는 패키지 경계 관점에서 일관적이지 않다.
  - 응답 포맷(`ApiResponse`), DTO 설계는 이 서브시스템이 컨트롤러를 소유하지 않으므로(번역 필드는 소비처 DTO에 실려 나간다) 해당 없음.

- **원칙 III (검증 가능한 변경) — 위반 1건 잔존, 1건은 완화됨.**
  1. **외부 AI API 실제 호출 — 완화(잔존).** 헌법은 "외부 AI API 호출(임베딩 등)은 테스트에서 실제 호출 대신 고정된 픽스처를 사용해 결정적으로 검증한다"고 규정하는데, `OpenAiTranslationClientRealApiTest`는 목킹 없이 실제 번역 모델(`gpt-6-luna`)을 호출한다(지원 언어 3개). 프롬프트가 요구하는 표기 규칙(FR-013)의 준수 여부는 모델 응답 자체가 검증 대상이라 목킹으로 대체할 수 없다는 것이 이 테스트를 유지하는 근거다. 대신 `@Tag("realApi")`로 표시하고 `backend/build.gradle`의 기본 `test` 태스크에서 `excludeTags`로 제외해, **키가 없는 환경에서도 나머지 테스트가 온전히 돌게** 했다(실행은 `./gradlew realApiTest` — 다만 이 개발 환경은 한글 경로 때문에 Gradle 경유 테스트 실행이 전부 `ClassNotFoundException` 으로 실패하므로, 로컬에서는 IDE 의 JUnit 실행 구성으로 클래스를 직접 돌려야 한다. 이 태스크는 CI(경로에 한글이 없는 러너)를 전제로 정의한 것이다). 헌법 문언상 "실제 호출"이라는 사실은 남으므로 위반으로 계속 기록한다.
  2. **CI 테스트 단계 부재 — 잔존.** 헌법은 "테스트는 항상 빌드 이전의 별도 CI 단계에서 수행한다"고 규정하지만, `.github/workflows/backend-deploy.yml`에는 테스트 잡이 없고 `backend/dockerfile`은 `./gradlew clean bootJar -x test`로 빌드한다. 즉 **배포 파이프라인에서 어떤 테스트도 실행되지 않는다**. 헌법이 "docker build 단계에서 테스트를 실행하지 않는다"고 한 것은 지켜지지만, 그 대안으로 요구한 "빌드 이전 별도 CI 단계"가 존재하지 않는다.
  - 반면 길이 가드는 원칙 III에 부합한다 — `OpenAiTranslationClientTest`가 외부 의존성 없는 순수 JUnit 단위 테스트로 배수(6배)·하한(60자) 경계를 결정적으로 고정한다. 서비스→DTO 배선도 번역 클라이언트를 목킹한 `DisasterAlertServiceTest`가 결정적으로 검증한다.
  - **남은 권고**: 빌드 이전 CI 테스트 잡을 추가해야 원칙 III을 온전히 만족한다.

- **원칙 IV (정직한 문서화) — 이 문서화 과정에서 발견한 문서 결함 1건 + 코드 결함 2건, 그중 2건 해소.**
  1. `docs/PRD.md:66`과 `docs/TRD.md:68`이 법정동 명칭을 번역 API의 스케줄러 번역 대상으로 서술한다. 실제로는 `legal_district_translation`이 Flyway 시드 테이블이며 런타임 번역 호출이 없다(`specs/004-legal-district-matching/spec.md` FR-017). 2026-08-09 DeepL→OpenAI 교체 시 문구만 바꾸면서 이 오류가 그대로 옮겨졌다. spec.md FR-011가 이 경계를 `MUST NOT`으로 못박았고, **저장소에 상충하는 두 계약이 남지 않도록 이번 문서화와 함께 `docs/PRD.md`·`docs/TRD.md`도 정정했다** — 두 문서는 이제 재난문자·이벤트 제목 번역(OpenAI 런타임)과 법정동 명칭 번역(Flyway 시드 조회)을 분리해 서술하고, 상세는 이 명세와 `specs/004`에 위임한다.
  2. ~~동시 요청 시 HTTP 500~~ — **2026-09 UPSERT 로 막았고, 2026-11 앱 레벨 요청 병합으로 대체했다**. UPSERT(`ON CONFLICT DO NOTHING`)는 충돌만 막고 번역 API 중복 호출은 막지 못했다. 지금은 `TranslationRequestCoalescer`+실행자 첫머리 재확인으로 같은 키 동시 요청에서 번역·저장 작업이 한 번만 실행되고 저장은 `save()`다. 남은 한계는 인스턴스 간 비병합과 호출자 트랜잭션에 합류한 경로의 지연 커밋이다(`미해결 항목` #1).
  3. 지원 언어 범위 불일치 — 본문은 5개 언어, 법정동 시드는 3개 언어(EN/JA/ZH). VI/TH 사용자는 본문은 모국어, 지역명은 영어인 혼합 응답을 받았다. **2026-08-11 에 지원 언어를 EN/JA/ZH 로 좁혀 해소했다**(`미해결 항목` 표의 #3 — 해소 처리됨).
  셋 다 숨기지 않고 spec.md 예외 상황 절에 남겼다.

- **원칙 V (한글 커밋 컨벤션)** — 이 문서화 작업의 커밋은 `docs(spec):` 형식을 따른다.

## 프로젝트 구조

### 문서 (이 기능)

```text
specs/005-translation-pipeline/
├── plan.md                      # 이 파일
├── spec.md                      # 기능 명세 (as-built)
└── checklists/requirements.md   # 명세 품질 체크리스트
```
(`research.md`/`data-model.md`/`quickstart.md`/`contracts/`/`tasks.md`는 이미 구현이 끝난 기존 코드의 사후 문서화이므로 생성하지 않았다 — 001~004와 동일.)

### 소스 코드 (저장소 루트)

```text
backend/src/main/java/com/disaster/alert/alertapi/
├── global/translation/                          # 이 서브시스템의 핵심
│   ├── SupportedLanguage.java                   # 지원 언어 enum(EN/JA/ZH) + lang 파라미터 파싱
│   ├── OpenAiTranslationClient.java             # 번역 호출 + 프롬프트 + 길이 가드
│   └── TranslationService.java                  # 재난문자 본문/유형 번역 3경로 + DB 캐시
├── domain/event/service/EventTranslationService.java   # 이벤트 제목 번역(같은 패턴 복제)
├── scheduler/DisasterFetchScheduler.java        # 진입점 — 수집 직후 사전 번역 트리거
├── global/config/AsyncConfig.java               # translationExecutor 풀 정의 + @EnableConfigurationProperties
├── domain/disasteralert/service/DisasterAlertService.java   # 소비처(상세 1 + 목록 3)
└── domain/event/service/EventQueryService.java              # 소비처(목록 1 + 상세 1)

backend/src/main/resources/
├── application.yml                              # spring.ai.openai.chat
└── db/migration/
    ├── V3__create_disaster_alert_translation.sql
    └── V40__create_disaster_event_translation.sql

backend/src/test/java/com/disaster/alert/alertapi/
├── global/translation/OpenAiTranslationClientTest.java              # 순수 단위(길이 가드 경계)
├── global/translation/OpenAiTranslationClientRealApiTest.java                   # 통합(실제 OpenAI 호출, 고정 원문, @Tag("realApi"))
├── domain/disasteralert/service/DisasterAlertServiceTest.java                   # 통합(번역 클라이언트 목킹, lang→DTO 배선)
├── global/translation/TranslationRequestCoalescerTest.java          # 순수 단위(같은 키 동시 호출은 work 1회 실행·결과 공유)
├── global/translation/TranslationServiceTest.java                   # 순수 단위(재난문자 경로 안쪽 재확인)
├── domain/event/service/EventTranslationServiceTest.java            # 순수 단위(이벤트 제목 경로 동시 요청 병합·안쪽 재확인)
└── domain/disasteralert/service/DisasterAlertServiceTranslationConcurrencyTest.java  # 통합(CountDownLatch로 동시 요청 재현, 동시 요청 회귀 테스트)
```

**구조 결정**: 번역 클라이언트와 재난문자 번역 서비스는 `global/translation`에, 이벤트 제목 번역은 `domain/event`에 배치되어 있다. 번역 전용 컨트롤러나 엔드포인트는 존재하지 않는다. 다만 진입 경로는 둘로 갈린다 — **조회 시점 lazy 번역**은 소비처(`DisasterAlertService`, `EventQueryService`)가 기존 조회 API의 `?lang=` 파라미터를 받아 조회 로직 안에서 직접 호출하고, **수집 시점 사전 번역**은 `DisasterFetchScheduler`가 `saveData(raw)` 직후 요청 파라미터 없이 `translateAndSaveAsync`를 호출하는 내부 경로다(`DisasterFetchScheduler.java:39-43`). 즉 `?lang=`은 사용자 응답과 lazy 번역만 제어하며, 사전 번역은 그와 무관하게 지원 언어 전체로 실행된다.

## 트리거 경로와 트랜잭션 경계

| 경로 | 진입점 | 스레드/트랜잭션 | 실패 격리 단위 |
|------|--------|----------------|----------------|
| ① 수집 시점 사전 번역 | `DisasterFetchScheduler.java:43` → `translateAndSaveAsync` | `@Async("translationExecutor")` + 자체 `@Transactional`(호출자와 분리). 안쪽은 `coalesceTranslate` 경유 | 언어 1개 (`translateAndSaveAsync`의 언어별 `try/catch`) |
| ② 조회 시점 lazy 단건 | `DisasterAlertService.getAlertDetail` / `EventQueryService.detail` → `ensureTranslated` (캐시 선확인 → `coalesceTranslate`) | 호출자 `@Transactional` 없음 — 재난문자·이벤트 제목 모두 2026-11 제거 | 요청 1건 (`ensureTranslated`의 `catch`) |
| ③ 조회 시점 lazy 일괄 | `DisasterAlertService`의 `applyTranslationsTo*` 3곳 / `EventQueryService.list` → `ensureTranslatedBatch` | 호출자 `@Transactional` 없음 — 재난문자·이벤트 제목 모두 | 알림(이벤트) 1건 (`ensureTranslatedBatch`의 루프 안 `catch`) |

**①의 실행 순서**: 수집 스케줄러는 신규 알림 ID마다 번역 → FCM 알림 → 클러스터링 → cross-region을 순서대로 호출한다(`DisasterFetchScheduler.java:41-50`). 번역이 `@Async`라 뒤 세 단계를 블로킹하지 않는다. `translationExecutor`는 core 5 / max 10 / queue 100이다(`global/config/AsyncConfig.java:22-27`).

**②③의 트랜잭션 합류와 동시 요청 처리의 변천**: 최초 구현은 호출부 `@Transactional`에 `ensureTranslated`가 합류하는 구조였다. 그때는 번역 캐시 저장이 `save()`라 INSERT를 즉시 실행하지 않고 예약만 했는데(복합 `@EmbeddedId`라 flush가 지연됨), 동시 요청 두 개가 같은 `(alertId, languageCode)`를 미존재로 판단하면 둘 다 저장을 예약했다. 그 INSERT는 `ensureTranslated`의 `catch`를 이미 벗어난 뒤(다음 조회의 auto-flush 시점)에야 나가서 PK 충돌이 잡히지 않고 전파됐고, 트랜잭션이 rollback-only로 마킹되어 `UnexpectedRollbackException`(HTTP 500)으로 끝났다. **2026-09에는 저장을 `ON CONFLICT DO NOTHING` UPSERT로 바꿔 충돌을 막았다** — 네이티브 쿼리라 호출 즉시 SQL이 나가 충돌 여부가 `catch` 안에서 결정됐다. 그러나 이는 DB 레벨 우회라 번역 API는 요청 수만큼 중복 호출됐다.

**2026-11에 UPSERT를 앱 레벨 요청 병합(single-flight)으로 대체했다.** `TranslationService`·`EventTranslationService`가 각자 `TranslationRequestCoalescer` 필드를 들고, 번역 호출 지점이 모두 `coalesceTranslate`를 거친다 — 같은 키(`DisasterAlertTranslationId`/`DisasterEventTranslationId`)의 동시 요청은 한 요청(실행자)만 번역·저장하고 나머지(합류자)는 그 결과(또는 예외)를 공유한다. 실행자가 끝나 맵에서 빠진 뒤 늦게 온 요청이 새 실행자가 되어 API를 또 부르는 틈은 `translateAndSaveInternal` 첫머리의 캐시 재확인으로 닫는다. `ensureTranslated`의 선확인은 코알레서 진입 자체를 아끼는 빠른 경로로 남겼다. 저장은 `save()`로 되돌렸고 재난문자 쪽 `upsert`는 삭제했다. 이벤트 쪽 `DisasterEventTranslationRepository.upsert`도 운영 호출부가 없고 테스트 참조(`never().upsert(...)`)를 `never().save(...)`로 바꾸면서 함께 삭제했다.

**트랜잭션 경계를 함께 걷지 않으면 요청 병합은 성립하지 않는다.** 저장이 호출부 트랜잭션에 합류하면 복합 `@EmbeddedId` 때문에 INSERT 가 커밋까지 지연되어, (가) 충돌이 `catch` 밖에서 터져 다시 HTTP 500 이 되고 (나) 커밋 전 행이 다른 트랜잭션에 보이지 않아 실행자 첫머리의 재확인이 무력해진다. 실제로 이벤트 제목 저장을 `upsert`에서 `save()`로 되돌린 직후 이 결함이 되살아난 것을 코드 리뷰에서 확인했다(`EventQueryService.detail`은 제목 번역 뒤 타임라인 알림 N건을 또 번역해 저장부터 커밋까지가 수 초에서 수십 초로 벌어진다).

그래서 번역을 부르는 메서드는 호출부까지 메서드 레벨 `@Transactional`을 걷었다 — 재난문자 쪽 `ensureTranslated`/`ensureTranslatedBatch`와 `getAlertDetail`·`getLatestAlert`, 이벤트 쪽 `EventQueryService.list`·`detail`, 사전 번역 `translateAndSaveAsync`가 그것이다. 이제 저장은 Spring Data 리포지토리 프록시의 짧은 트랜잭션에서 즉시 커밋되고, 느린 OpenAI 호출 동안 DB 커넥션을 쥐지 않는다. 걷어도 안전한 근거는 `DisasterAlert`·`DisasterEvent`와 응답 DTO에 지연 로딩 연관관계가 없다는 것이다(타임라인은 프로젝션 쿼리). 사전 번역은 덤으로 "언어 하나가 실패해도 나머지는 계속"이 저장 단계에서도 지켜지게 됐다 — 전에는 한 언어의 저장 실패가 rollback-only를 찍어 세 언어를 함께 버렸다.

**남은 한계**: 코알레서는 인스턴스 안에서만 병합한다 — 서버가 여러 대면 인스턴스마다 따로 돈다. 단일 인스턴스 운영을 전제한 보장이고, 늘린다면 분산 락이나 UPSERT 복귀가 필요하다. 또 **트랜잭션 경계가 이 보장의 전제**이므로, 번역을 부르는 메서드나 그 호출부에 `@Transactional`을 다시 붙이면 위 결함이 되살아난다 — 단위 테스트는 목 리포지토리라 이것을 잡지 못한다.

## 데이터 모델

두 캐시 테이블 모두 `(원본 ID, language_code)` 복합 PK다 — 이미 번역된 원본을 같은 언어로 다시 번역하지 않기 위한 멱등 키다.

**`disaster_alert_translation`** (`V3__create_disaster_alert_translation.sql:1-12`)

| 컬럼 | 비고 |
|------|------|
| `disaster_alert_id`, `language_code` | 복합 PK. `disaster_alert`에 FK |
| `translated_message` | `NOT NULL` — 본문 번역이 실패하면 행 자체를 만들지 않는다 |
| `translated_disaster_type` | nullable — 유형 번역만 실패해도 본문은 저장한다(`TranslationService.java:158-165`) |
| `translated_region_names` | **항상 `null`로 저장된다** |
| `translated_at` | |

`translated_region_names`가 항상 `null`인 이유: 지역명은 이 파이프라인이 아니라 `legal_district_translation` 시드 테이블에서 조회하기 때문이다. 같은 법정동이 여러 재난문자에 반복 등장하므로 알림별로 번역해 저장하는 것이 낭비라는 판단이며, 이 의도는 `TranslationService` 클래스 주석(`TranslationService.java:28-30`)과 저장 지점 주석(`TranslationService.java:167`)에 남아 있다. 컬럼 자체는 V3 스키마에 남아 있어 **사실상 사용되지 않는 컬럼**이다.

**`disaster_event_translation`** (`V40__create_disaster_event_translation.sql:3-9`)

`(disaster_event_id, language_code)` 복합 PK, `translated_title NOT NULL`, `disaster_events`에 `ON DELETE CASCADE`. V40 헤더 주석이 "disaster_alert_translation 패턴 복제"임을 명시한다.

## 엔진 교체 이력 (2026-08-09)

DeepL Free는 계정당 **월간이 아니라 평생 누적** 쿼터라 소진 후 리셋되지 않는다. 운영에서 주 키와 예비 키가 모두 456 Quota exceeded로 막혀 번역이 영구 정지됐고(로그상 요청마다 두 키를 순회하며 실패 왕복만 반복), 외국어 조회 시 재난문자 본문이 한국어 원문 그대로 노출됐다. 새 Free 키를 계속 발급받는 방식이 지속 가능하지 않아 이미 임베딩·LLM 판정에 쓰던 OpenAI로 옮겼다.

교체와 **함께** 바뀐 것들:

| 항목 | 변경 |
|------|------|
| 클라이언트 | `DeepLTranslationClient`(2키 폴백, HTTP 456 감지) 삭제 → `OpenAiTranslationClient`(Spring AI `ChatClient`) 신설 |
| 설정 | `deepl.api-key`/`api-key2`/`api-url`/`enabled` 제거. 자격증명은 `spring.ai.openai.api-key` 공유이므로 **번역 전용 환경변수가 없다** |
| 프롬프트 | DeepL에는 지시할 방법이 없던 재난문자 표기 규칙(대괄호 발신 기관, `▲ · ※` 기호, "발효"의 경보 의미, 붙여 쓴 행정 용어)을 프롬프트로 규정 |
| 길이 가드 | 신설 — LLM이 설명·머리말을 덧붙일 수 있어 원문 대비 6배(하한 60자) 초과 시 폐기. DeepL 시절에는 불필요했다 |
| 상세 조회 예외 처리 | `ensureTranslated`에 `try/catch` 추가 — 쿼터 소진 기간에 외국어 상세 조회가 전부 500으로 떨어지고 Sentry가 도배된 사고의 후속 조치. 목록(`ensureTranslatedBatch`)은 원래부터 삼키고 있었다 |
| 모델 (교체 직후 후속 조정) | `gpt-4o-mini` → `gpt-4o`. 아래 "TH 지명 음차" 참고. 2026-08-11 TH 제거로 상향 사유는 소멸했으나 **mini 복귀를 시도했다가 JA 품질 저하가 실측돼 `gpt-4o` 유지**(당시 기록. 2026-12-26 에 `gpt-6-luna` 로 교체) |

번역 캐시는 소급 재번역되지 않으므로, 교체 이전 DeepL 번역과 이후 OpenAI 번역이 목록에 섞여 어투가 다를 수 있다.

### TH 지명 음차 — 프롬프트로 해결되지 않아 모델을 올린 경위

교체 직후 `gpt-4o-mini`로는 태국어 지명 음차가 안정적이지 않았다. `[태안군]` → `[เทศบาลตำบลแท안]` 로, **"태"는 태국 문자로 옮기고 "안"만 한글로 남는 부분 실패**가 재현됐다(EN/JA/ZH/VI는 정상).

프롬프트로 세 번 시도했다.

1. 지명 규칙을 한 덩어리로 묶고 "최종 출력에 한글이 한 글자도 남아서는 안 된다"를 불변 조건으로 추가 → 실패
2. 음차를 "먼저 로마자로 옮긴 뒤 그 발음을 대상 언어 문자로 표기"하는 2단계로 지시하고, 예시로 `태안 → Taean`을 제시 → **통과**
3. 리뷰에서 "프롬프트 예시와 테스트 픽스처가 같은 지명이라 규칙 일반화가 아니라 예시 암기를 검증하는 셈"이라는 지적을 받아 예시를 순천·경주로 교체 → **글자 하나까지 동일한 출력으로 재실패**

3번이 결정적이었다. 2번의 통과는 규칙이 일반화된 것이 아니라 예시를 암기한 결과였다. 지시 이해가 아니라 모델의 음차 능력 문제로 확정하고, **번역 모델만** `gpt-4o`로 올렸다. 효과가 확인되지 않은 로마자 경유 지시는 걷어냈다 — 남겨두면 고유 음역 관행이 있는 언어(JA 가나 음독, ZH 한자음 대응)까지 영어 발음 경유로 왜곡할 위험만 있다.

### 후속(2026-08-11): TH 제거로 상향 사유가 소멸했지만 `gpt-4o` 를 유지한 이유

상향의 근거가 태국어 음차 하나뿐이었으므로, TH 가 지원 언어에서 빠지면서 그 근거는 소멸했다. 실제로 `gpt-4o-mini` 로 되돌려 본 뒤 동일 JA 원문 10건으로 측정했고, **품질 저하가 확인되어 `gpt-4o` 로 되돌렸다.**

| 지표 | DeepL(기준선) | `gpt-4o` | `gpt-4o-mini` |
|---|---|---|---|
| 한글 잔존 | 0건 | 0건 | 0건 |
| 기호·대괄호 보존 | 10/10 | 10/10 | 10/10 |
| 발신 기관 통용 한자 표기 | 10/10 | 7/10 | **5/10** |
| `발효` → `発令` | 3/3 | 1/3 | 2/3 |
| `폭염` → `猛暑` | 6/6 | 6/6 | **2/6** |
| 건당 평균 소요 | — | 1.26s | 1.55s |

mini 는 곡성군을 `谷城郡` 대신 `ゴクソン郡`, 성수JC 를 `聖水JC` 대신 `ソンスJC` 로 옮겨 가타카나로 후퇴했고, 음차 자체도 틀렸다(염치 → `エムチ`, "염"은 `ヨム`). `폭염`은 6건 중 4건에서 `熱波` 가 됐다 — 뜻이 통하지 않는 말은 아니지만 기상 경보 용어가 아니고, 같은 표본 안에서 `熱波警報` 과 `猛暑警報` 이 섞였다. 지연시간도 줄지 않아 이득은 요금뿐이었다.

로마자 경유 지시를 걷어낸 판단은 그대로 유지한다 — 그것은 TH 여부와 무관하게 "효과가 확인되지 않은 지시"였기 때문이다.

**모델 상향으로도 지명 표기가 완전히 해결되지는 않는다.** `gpt-4o` 역시 통용 표기를 아는 지명은 맞히지만(谷城郡·茂朱郡·瑞山市) 모르는 지명은 한자를 날조한다(수락→`修楽`, 염치→`廉置`, 염성→`廉城`). 위 표에서 mini 가 뒤진 두 지표(발신 기관 표기, `폭염` 용어)는 각각 **시드 표기 주입·치환**과 **재난 용어 대조표 주입**으로 결정론적으로 해결되는 항목이므로, 그 둘이 들어가 모델 능력 의존이 사라진 뒤에야 mini 재검토가 의미를 갖는다.

### 후속(2026-12-26): `gpt-4o` 종료에 대비해 `gpt-6-luna` 로 교체

`gpt-4o` 가 2027-01-14 에 OpenAI API 에서 종료돼 모델을 바꿨다. 2026-12-25 100건 비교의 수치와 통과 기준은 [model-selection.md](./model-selection.md) 에 있다. 용어와 형식 항목은 기준에 조금 못 미쳤고 사용자가 알고 교체를 결정했다. 요청에는 `reasoning_effort: none` 과 `temperature: 0` 을 싣는다(`OpenAiTranslationClientRequestTest` 가 요청 본문을 검증한다). 일본어 번역 전체가 중국어로 나온 사례가 있어, JA 결과가 20자 이상인데 가나가 없으면 한 번 다시 부르고 그래도 없으면 예외로 원문 폴백한다. 위의 `gpt-4o` 관련 절은 당시 기록이다.

## 미해결 항목

| # | 항목 | 고쳐야 할 위치 |
|---|------|----------------|
| ~~1~~ | ~~**동시 요청 PK 충돌 → HTTP 500.**~~ **2026-09 UPSERT 로 막았고, 2026-11 앱 레벨 요청 병합으로 대체(단일 인스턴스 기준 해소)** — "존재 확인 → 저장"이 원자적이지 않아 같은 `(alertId, languageCode)`를 동시 저장하면 커밋 시점에 충돌하고 호출자 트랜잭션이 rollback-only가 되어 500이 났다. UPSERT는 충돌만 막고 번역 API 중복 호출은 못 막아, 같은 키 동시 요청을 `TranslationRequestCoalescer`로 병합(+실행자 첫머리 재확인)하고 저장은 `save()`로 되돌렸다. 저장이 즉시 커밋돼야 재확인이 작동하므로 `EventQueryService.list/detail`과 `translateAndSaveAsync`의 `@Transactional`도 함께 걷었다(2026-11-04, 되돌린 직후 회귀가 코드 리뷰에서 확인됨). **남은 한계**: 인스턴스 간 비병합. | `global/translation/TranslationRequestCoalescer.java`, `global/translation/TranslationService.java`(`coalesceTranslate`·`translateAndSaveInternal`), `domain/event/service/EventTranslationService.java`(같은 구조), `domain/event/service/EventQueryService.java`(`@Transactional` 호출부), `domain/event/repository/DisasterEventTranslationRepository.java`(`upsert` 삭제됨), 테스트 `TranslationRequestCoalescerTest`·`TranslationServiceTest`·`EventTranslationServiceTest`·`DisasterAlertServiceTranslationConcurrencyTest` |
| 2 | **`SupportedLanguage` ↔ `LANGUAGE_NAMES` 이원화.** enum에만 언어를 추가하면 런타임 `IllegalArgumentException`이 난다. `LANGUAGE_NAMES`를 읽는 곳은 `translate()` 한 곳뿐이다(2026-12-15 재확인). **두 단계로 나눠 고친다.** (1) 언어명을 enum 필드로 올리고(`EN("en", "영어")` 형태) `translate()`는 `String targetLang`을 그대로 받아 `SupportedLanguage.valueOf`로 이름을 찾는다 — 시그니처가 안 바뀌어 테스트를 건드리지 않는다. `SupportedLanguage` javadoc의 "함께 고칠 곳 1번"도 지운다. (2) 그 뒤 `translate()`가 `SupportedLanguage`를 받게 하면 예외 경로 자체가 사라지지만, `translate(anyString(), eq("JA"))`로 모킹한 테스트 6개 파일(`DisasterAlertServiceTest`·`DisasterAlertServiceTranslationConcurrencyTest`·`EventTranslationServiceTest`·`TranslationServiceTest`·`OpenAiTranslationClientRealApiTest` 등)을 함께 고쳐야 한다. 단계 (1) 뒤 지원하지 않는 코드의 예외 메시지가 `valueOf` 기본 메시지로 바뀌지만, 호출부는 모두 enum의 `getDbCode()`를 넘겨 실제로 발생하지 않는다. | `global/translation/SupportedLanguage.java`(enum 상수·javadoc), `global/translation/OpenAiTranslationClient.java`(`LANGUAGE_NAMES`·`translate`), 호출부 `TranslationService.translateAndSaveInternal`·`EventTranslationService`(제목 번역) |
| ~~3~~ | ~~**번역 대상 언어(5개) vs 법정동 시드 언어(3개) 불일치.**~~ **2026-08-11 해소** — 세 선택지(VI/TH 시드 신설 / 지원 언어 축소 / 혼합 표시를 의도된 동작으로 문서화) 중 **지원 언어 축소**를 택해 `SupportedLanguage`에서 VI/TH 를 제거했다. 이제 번역 대상 언어와 법정동 시드 언어가 모두 EN/JA/ZH 로 일치한다. 구조적으로 두 파이프라인이 여전히 별개이므로, **한쪽만 언어를 늘리면 같은 불일치가 재발한다**. | (해소됨) |
| 4 | **CI 테스트 단계 부재.** 배포 파이프라인에서 어떤 테스트도 실행되지 않는다(헌법 원칙 III). 실 API 테스트를 기본 실행에서 분리하는 절반은 `@Tag("realApi")` + `excludeTags` 로 처리됐고, 남은 절반이 이 항목이다. | `.github/workflows/backend-deploy.yml`(빌드 이전 테스트 잡 신설 — `./gradlew test` 는 `realApi` 태그를 제외하므로 API 키 없이 실행 가능하다) |
| 5 | **`translated_region_names` 컬럼이 항상 `null`.** 사실상 미사용 컬럼이다. 제거하려면 Flyway 마이그레이션이 필요하고, 남겨두려면 "의도적으로 비워둠"을 스키마 주석에 남기는 편이 낫다. | `backend/src/main/resources/db/migration/`(새 마이그레이션), `domain/disasteralert/model/DisasterAlertTranslation.java` |

## 이 파이프라인이 건드리지 않는 경계

- **임베딩·클러스터링·위험도**: `EventClusteringService`는 한국어 원문(`disaster_alert.message`)만 임베딩한다(`domain/event/service/EventClusteringService.java:173,206`). 번역 엔진 교체·번역 실패가 벡터·코사인 유사도·이벤트 구성·위험도 점수를 바꾸지 않는다(spec.md FR-016). 2026-08-09 교체 당시 두 DeepL 키가 모두 소진돼 번역이 전무한 상태에서도 이벤트·위험도가 정상 동작한 것이 이 독립성의 실증이다.
- **법정동 명칭 번역**: `legal_district_translation`은 Flyway 시드 테이블이고 런타임 번역 호출이 없다(spec.md FR-011). 상세는 `specs/004-legal-district-matching/spec.md` FR-017·FR-018에 위임한다.
- **프론트엔드 언어 선택 상태**: `languageStore`와 `?lang=` 파라미터 전달 경로는 범위 밖이다 — 백엔드가 `lang`을 수신한 시점부터를 다룬다.
- **사용자 제보 알림(`user_disaster_alert`)**: 번역 경로를 타지 않는다. `translateAndSaveInternal`은 `disasterAlertRepository`(공식 재난문자)만 조회한다(`TranslationService.java:149`). 이 전제가 프롬프트 인젝션 위험 평가의 근거이므로, 사용자 생성 콘텐츠를 번역 대상에 추가하면 재평가가 필요하다.

## 복잡도 추적

> **헌법 검사에서 위반 사항이 있어 정당화가 필요한 경우에만 작성**

| 위반 사항 | 필요한 이유 | 더 단순한 대안을 거부한 이유 |
|-----------|------------|-------------------------------------|
| `OpenAiTranslationClient`가 raw `IllegalArgumentException`/`IllegalStateException`을 던짐 (원칙 II) | 이 예외들은 API 응답이 아니라 "이 번역은 실패했으니 원문으로 폴백하라"는 내부 신호다. `ErrorCode`는 클라이언트에 나갈 에러 코드를 정의하는 열거형인데, 사용자에게 전달되지 않는 내부 신호마다 항목을 추가하면 열거형이 실제 API 계약과 무관한 값으로 오염된다 | 호출 측이 전부 삼켜 `GlobalExceptionHandler`에 도달하지 않음을 확인했다(위 원칙 II 감사). 규약이 방지하려는 문제(비표준 에러 바디 노출)가 발생하지 않으므로 이번 문서화 범위에서 변경하지 않았다. 다만 "문언상 위반"이라는 사실 자체는 숨기지 않고 기록한다 |
| 재난문자 번역은 `global/`, 이벤트 제목 번역은 `domain/event/`에 배치 (원칙 II) | 재난문자 번역이 먼저 만들어졌고 이벤트 제목 번역은 나중에 그 패턴을 복제하면서 자기 도메인 안에 놓인 것으로 보인다(코드·커밋에 명시적 근거 없음 — 추정) | 이미 배포되어 동작 중이고, 패키지 이동은 임포트 경로 변경 외에 기능적 이득이 없다. 다만 `global`이 특정 도메인(`disasteralert`)을 아는 구조라는 사실은 기록한다 |
| 실제 OpenAI를 호출하는 통합 테스트 + CI 테스트 단계 부재 (원칙 III) | 프롬프트가 요구하는 표기 규칙(FR-013)의 실제 준수 여부는 목킹으로 검증할 수 없다 — 모델 응답 자체가 검증 대상이기 때문이다 | 목킹 테스트로 대체 불가능한 검증이라 실제 호출 테스트 자체는 유지할 가치가 있으나, **기본 실행 경로에서 분리하지 않은 것**은 정당화되지 않는다(미해결 항목 #4). CI 테스트 단계 부재도 마찬가지로 정당화 사유가 없는 공백이다 |
