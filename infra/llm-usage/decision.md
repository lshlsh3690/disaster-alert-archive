# 결정 기록: LLM 사용량 기록에 LiteLLM 프록시를 고른 이유

**작성**: 2026-11-27 | **구성·사용법**: [README.md](README.md) | 임베딩 모델 비교(`specs/012-embedding-model-selection/`)를 하며 정했다.

모델 비교 때 회사·모델별 토큰·비용을 화면으로 보고, 실행별 비용을 나누고, 유료 호출에 상한을 걸려고 게이트웨이를 들였다(사용자 결정, 로컬만·운영은 추후). 구성은 `infra/llm-usage/`.

**고른 이유 (사용자 판단, 2026-11-27)**

- **무료가 가장 중요했다.** 라이선스 없이 셀프 호스팅으로 쓸 수 있어야 했다.
- **OpenAI 와 같은 인터페이스로 여러 모델을 묶어 준다.** 지금 OpenAI 플랫폼에서 발급한 API 키로 임베딩 모델도 OpenAI 모델을 쓰고 있어서, 같은 OpenAI 형식 그대로 프록시로 바꿔 붙이는 전환이 가장 낫다고 봤다(앱은 주소·키만 바꾼다).
- **Grafana·Prometheus 는 게이트웨이의 트래픽 문제에 대비해 미리 둔 것이다.** LLM 게이트웨이를 호출 경로에 두면 트래픽 관련 트러블슈팅(지연, 실패, 몰림)이 생길 것으로 예상해, 그것까지 볼 수 있게 일단 로컬에 설정만 해 두었다. 지금 실험의 사용량 원본은 Grafana 가 읽는 DB 기록이고, Prometheus 지표는 그 대비용이다.
- 실행마다 가상 키를 따로 발급해 쓰는 방식도 사용자 제안이다.

**검증한 것 — 위 판단을 뒷받침하는 사실(작성: Claude, 같은 날 확인)**

필요 조건(이 프로젝트 기준):

1. 로컬 셀프 호스팅·무료(라이선스 키 없이).
2. OpenAI 형식 프록시 — Spring AI OpenAI 클라이언트의 `base-url` 만 바꿔 붙는다(앱 코드 변경 없음).
3. 로컬 TEI(OpenAI 형식 `/v1/embeddings`)로도 보내고, **임베딩 호출**도 기록한다.
4. 실행별 키에 **허용 모델과 예산 상한**을 걸어 승인 밖 유료 호출을 막는다(spec FR-016·FR-020).
5. 30초 안팎으로 끝나는 배치 도구 호출도 빠짐없이 남는다(호출마다 DB 에 1행).
6. 가볍다 — 개발 PC, 이미 있는 Postgres 컨테이너를 재사용.

조건 4 의 한계(2026-12-05 공식 문서 확인, 실제 차단은 재보지 않음): 기본 설정에서는 남은 예산이 0보다 크면 예상 비용이 그보다 큰 요청도 받아, 마지막 요청이 상한을 조금 넘을 수 있다. 예산을 다 쓴 뒤의 요청은 거부한다. 엄격한 상한이 필요하면 `general_settings.fail_closed_budget_enforcement: true` 를 켜고(미리 거부는 v1.101.0 부터) 호출자가 `max_tokens` 를 지정한다 — 지정하지 않으면 예상 비용을 크게 잡아 정상 호출도 거부될 수 있다. 지금은 켜지 않았다. [budget reservation](https://docs.litellm.ai/docs/proxy/budget_reservation) · [fail-closed budgets](https://docs.litellm.ai/docs/proxy/fail_closed_budgets)

후보 비교:

| 후보 | 방식 | 판단 |
|---|---|---|
| **LiteLLM 프록시** (`ghcr.io/berriai/litellm:main-stable`) | 프록시. 호출마다 `LiteLLM_SpendLogs` 1행(Postgres) | **채택.** 컨테이너 1개 + 기존 Postgres 의 DB 하나. 2026-11-27 직접 확인: TEI 3개·OpenAI·`gpt-4o-mini` 라우팅, 임베딩 토큰·비용 기록(`3small`·`3large` 비용이 토큰×단가와 같음), 가상 키의 허용 모델 제한(허용 밖 모델 거부)과 예산 상한 설정이 라이선스 없이 동작, Prometheus 지표(`litellm_input_tokens_metric_total` 등)도 나옴. 한계: TEI 모델에 `dimensions` 를 보내면 거부해 `drop_params` 필요, Prometheus 카운터는 재시작하면 0부터, 일부 기능의 라이선스 경계가 버전마다 다르다는 자료가 있다(검색 땐 Prometheus 지표를 Enterprise 로 적은 자료가 있었으나 이 버전에서는 나왔다) |
| Portkey AI Gateway | 프록시(MIT) | 보류. 예산 한도를 2.0 에서 오픈소스로 넣는다는 발표가 있으나 pre-release 이고, 다른 공식 문서·엔터프라이즈 페이지는 키 예산을 엔터프라이즈 기능으로 적는다 — 조건 4 를 무료로 쓸 수 있는지 확인되지 않았다 |
| Helicone | 관측(+ 별도 AI Gateway) | 기각. 셀프 호스팅이 Web·Worker·Jawn·Supabase·ClickHouse 5개 구성, 최소 4코어·8GB. 프록시는 별도 AI Gateway 를 함께 띄워야 한다(Jawn 의 프록시 경로 제거). 셀프 호스팅의 예산 상한은 확인하지 못했다 — 조건 6·4 |
| Langfuse | 기록 수집(트레이싱), 호출 경로 밖 | 이번엔 기각, **운영 도입 때 재검토 후보.** 셀프 호스팅이 web·worker·Postgres·ClickHouse·Redis·S3 로 무겁고, 앱에 OpenTelemetry 계측을 더해야 하며, 호출을 막는 예산 상한은 게이트웨이 기능이라 해당 없다 — 조건 2·4·6. 장점은 호출 경로에 끼지 않아 운영 장애 지점을 늘리지 않는 것 |
| 호스팅형(Cloudflare AI Gateway, OpenRouter 등) | 외부 서비스 경유 | 기각. 로컬 TEI(localhost)로 보낼 수 없고, 요청이 외부 서비스를 거친다 — 조건 1·3 |
| 직접 구현(Spring 에서 사용량 표에 기록) | 앱 코드 | 기각. 단가표·키별 예산 차단·화면을 새로 만들어야 한다 — 조건 2·6. 같은 일을 하는 도구가 있다 |

**검토한 반론과 판단 (2026-11-27)** — 선택 이유를 받아 적은 뒤, 시니어 입장의 반론을 받고 사용자가 답했다.

| 반론 | 사용자 판단 / 대응 |
|---|---|
| 들어가는 돈은 0 이지만 구성·검증에 반나절이 들었고, 지켜본 금액은 지금까지 $0.003·012 전체 약 $2.5 라 도구가 더 비싸다 | **나에게는 시간보다 돈이 더 중요하다.** 유지 |
| 지금 후보는 OpenAI·TEI 모두 원래 OpenAI 형식이라 "묶어 준다"는 이점이 지금은 작다 | **OpenAI 만이 아니라 앞으로 여러 회사 모델을 통합 관리해야 해서, 확장 가능성을 보고 골랐다.** 유지 |
| `main-stable` 태그는 받을 때마다 바뀌고, 무료 기능 경계가 버전마다 움직인다 | 이미지를 검증한 1.111.0 의 digest 로 고정(`docker-compose.dev.yml`). 올릴 때 이 절의 확인을 다시 한다 |
| 프록시가 요청을 조용히 고칠 수 있다(`drop_params` 로 TEI 의 `dimensions` 를 버림) — 설정을 실수해도 에러 대신 다른 조건으로 돈 결과가 나올 수 있다 | (1) `drop_params` 는 TEI 세 모델에만, 전역으로 켜지 않는다(OpenAI 모델은 잘못된 파라미터가 에러로 난다). (2) 후보마다 큰 채우기 전에 같은 20건을 직접 호출과 프록시로 채워 같은 알림의 두 벡터 거리가 0.01 이하인지 본다(`backend/evaluation/README.md` "다른 임베딩 모델로 재클러스터링"). (3) 채운 뒤 저장 벡터 차원과 프록시 기록의 `model_group`·`api_base` 가 의도한 모델인지 대조한다. 가상 키의 허용 모델이 다른 모델 호출을 막는다 |
| 형식이 다른 회사(Claude 등)를 OpenAI 형식으로 번역해 부르면 고유 API 로 쓸 때와 결과가 달라질 수 있다 | 012 의 임베딩 후보는 모두 원래 OpenAI 형식이라 해당 없음. 다른 회사 모델을 비교할 때(예: LLM 판사·번역) — 번역 경로 대신 LiteLLM 의 고유 형식 통과(pass-through) 경로를 쓰고 앱은 그 회사의 Spring AI 모듈로 부른다(통과 경로의 범위·비용 기록은 **그때 문서와 실측으로 확인**). 비교 전에 같은 질문 20~30개를 고유 API 직접 호출과 프록시 경유로 보내 결과가 같은지 먼저 본다 |
| Grafana·Prometheus 는 아직 없는 문제에 대한 대비이고, 알림 없는 대시보드는 열어 볼 때만 쓸모 있다 | 게이트웨이를 호출 경로에 둘 때의 트래픽 트러블슈팅 대비로 로컬에 설정만 해 둔 것(위 사용자 판단). 운영 도입 때 알림과 함께 다시 설계한다 |

**운영 도입 때(추후)**: 프록시를 운영 호출 경로(수집 루프의 임베딩, LLM 폴백, 번역, 일일 채점)에 끼우면 프록시 장애가 곧 수집·클러스터링 장애가 된다. 그래서 운영은 LiteLLM 을 그대로 쓸지, 호출 경로 밖의 Langfuse 로 갈지를 다시 비교한다. 이때 위 "확인되지 않았다" 항목(Portkey 예산, Helicone 예산, Langfuse 의 새 AI Gateway)도 그 시점 문서로 다시 확인한다.

**출처(2026-11-27 확인)**: LiteLLM Enterprise 기능 목록 https://docs.litellm.ai/docs/proxy/enterprise · LiteLLM Prometheus https://docs.litellm.ai/docs/proxy/prometheus · Portkey Gateway 2.0 https://portkey.ai/blog/gateway-2-0/ · Portkey 기능 비교 https://docs.portkey.ai/docs/product/product-feature-comparison · Helicone 셀프 배포 https://docs.helicone.ai/getting-started/self-deploy · Langfuse 셀프 호스팅 https://langfuse.com/self-hosting · Langfuse ClickHouse https://langfuse.com/resources/engineering/clickhouse-for-self-hosted-langfuse
