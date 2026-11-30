# LLM 사용량 기록 (로컬 전용)

모델 비교 실험(예: specs/012 임베딩 모델 선정)의 호출을 **LiteLLM 프록시**로 모아, 모델별 토큰·비용을 **Grafana** 에서 본다.
운영에는 아직 쓰지 않는다(운영 도입은 별도 작업, 2026-11-27 결정). LiteLLM 을 고른 이유(무료, OpenAI 와 같은 인터페이스로 여러 모델을 묶음)와 다른 게이트웨이 비교는 [specs/012 research R11](../../specs/012-embedding-model-selection/research.md).
Prometheus·Grafana 는 게이트웨이를 호출 경로에 둘 때 생길 트래픽 문제(지연·실패·몰림)의 트러블슈팅에 대비해 미리 설정해 둔 것이다.

```
평가 도구 ──▶ LiteLLM 프록시(:4000) ──▶ OpenAI / TEI 컨테이너(:8081~8083)
                 │ 호출 1건마다 1행
                 ▼
         Postgres 의 litellm DB ("LiteLLM_SpendLogs") ◀── Grafana(:3001)
                 │
                 └─ /metrics/ ◀── Prometheus(:9090) — 보조(재시작하면 카운터가 0부터)
```

## 띄우기

저장소 루트에서. `DATABASE_URL` 을 `.env.dev` 의 `POSTGRES_USER`·`POSTGRES_PASSWORD` 로 만들기 때문에 `--env-file` 이 필요하다.

```bash
# 처음 한 번: 기록용 데이터베이스를 앱 DB 와 따로 만든다(LiteLLM 이 첫 기동 때 자기 표를 만든다)
docker exec postgres sh -c 'psql -U "$POSTGRES_USER" -d postgres -c "create database litellm"'

docker compose --env-file .env.dev -f docker-compose.dev.yml --profile llm-usage up -d litellm prometheus grafana
```

TEI 후보를 쓸 때는 TEI 컨테이너도 떠 있어야 한다(specs/012 contracts 1절). 평소처럼 `up postgres redis` 만 하면 이 셋은 뜨지 않는다.

| 화면 | 주소 | 로그인 |
|---|---|---|
| Grafana 대시보드 "LLM 사용량 (로컬)" | http://127.0.0.1:3001 | admin / admin (처음 접속 때 바꾸라고 나온다) |
| LiteLLM 관리 화면 | http://127.0.0.1:4000/ui | admin / `sk-local-llm-usage` |
| Prometheus | http://127.0.0.1:9090 | 없음 |

포트는 모두 `127.0.0.1` 에만 열린다. 프록시 키 `sk-local-llm-usage` 는 로컬 전용이며, 진짜 OpenAI 키는 프록시 컨테이너만 가진다(`.env.dev` 의 `OPENAI_API_KEY`).

## 모델 추가

1. [litellm-config.yaml](litellm-config.yaml) 의 `model_list` 에 모델을 더한다. `model_name` 은 앱이 요청에 넣는 모델 이름과 같아야 한다.
   - OpenAI 계열: `model: openai/<모델>`, `api_key: os.environ/OPENAI_API_KEY`. 단가는 LiteLLM 내장표를 쓴다.
   - 로컬(TEI 등 OpenAI 형식 서버): `api_base: http://host.docker.internal:<포트>/v1`, `input_cost_per_token: 0`.
     TEI 는 `dimensions` 를 보내면 LiteLLM 이 거부하므로 `drop_params: true` 를 둔다.
2. `docker restart litellm`.
3. 그 모델을 쓸 실행 키가 있으면 허용 모델에 넣는다(아래 "실행별 가상 키").

## 읽는 법

- **비용**은 LiteLLM 내장 단가표 × 응답의 실제 토큰이다. 실제 청구 금액의 원본은 OpenAI·Anthropic 대시보드다. 로컬 모델은 0.
- **토큰 수를 모델끼리 바로 비교하지 않는다.** 토크나이저가 회사·모델마다 달라 같은 입력이라도 토큰 수가 다르다
  (2026-11-27 같은 알림 274건: Qwen 22,319 · e5 20,035 · BGE 13,459). 모델끼리는 같은 입력의 비용으로 비교한다.
- 실험은 실행마다 **가상 키**를 따로 쓴다(아래). 기록의 `metadata.user_api_key_alias` 에 키 별칭이 남아, 대시보드 맨 위 "가상 키" 와
  "실행(가상 키) × 모델" 표로 실행별 비용을 본다. 요청에 `x-litellm-tags` 헤더를 붙이면 "실험 태그" 로도 거를 수 있다.
- 실패한 호출도 `status <> 'success'` 로 남는다(토큰 0). 요청·응답 본문은 저장하지 않는다(`store_prompts_in_spend_logs: false`).

## 직접 조회

```sql
-- psql -U <사용자> -d litellm
select t as tag, model_group, count(*) calls, sum(prompt_tokens) tokens, sum(spend) spend
  from "LiteLLM_SpendLogs", jsonb_array_elements_text(request_tags) t
 where status = 'success' and t not like 'User-Agent%'
 group by 1, 2 order by 1, 2;
```

`"startTime"` 은 UTC 다.

## Claude Code 사용량

Claude Code 자신의 토큰·비용도 같은 Grafana 에서 본다(대시보드 "Claude Code 사용량 (로컬)"). LiteLLM 을 거치지 않는다 —
Claude Code 가 OpenTelemetry 로 지표를 Prometheus 의 OTLP 수신 주소에 직접 밀어 넣으므로 호출 경로는 그대로다.

```
Claude Code ──(OTLP http, 30초마다)──▶ Prometheus(:9090 /api/v1/otlp/v1/metrics) ◀── Grafana(:3001)
```

켜기: **사용자 설정** `~/.claude/settings.json` 의 `env` 에 넣고 Claude Code 를 다시 연다. 저장소의 `.claude/settings.json`·`settings.local.json` 에
두면 Claude Code 가 OTEL 변수를 무시한다.

```json
"CLAUDE_CODE_ENABLE_TELEMETRY": "1",
"OTEL_METRICS_EXPORTER": "otlp",
"OTEL_EXPORTER_OTLP_PROTOCOL": "http/protobuf",
"OTEL_EXPORTER_OTLP_METRICS_ENDPOINT": "http://127.0.0.1:9090/api/v1/otlp/v1/metrics",
"OTEL_METRICS_INCLUDE_SESSION_ID": "false",
"OTEL_METRIC_EXPORT_INTERVAL": "30000"
```

- Prometheus 는 `--web.enable-otlp-receiver --enable-feature=otlp-deltatocumulative` 로 뜬다(`docker-compose.dev.yml`). Claude Code 는 delta 로 보내고
  Prometheus 가 누적 카운터로 바꿔 저장한다.
- `OTEL_METRICS_INCLUDE_SESSION_ID=false` 는 일부러다. 세션마다 시계열이 새로 생기면 `increase()` 가 각 시계열의 첫 표본을 세지 못해
  세션마다 첫 30초 분량이 빠진다. 끄면 (모델·종류·출처) 조합마다 시계열 하나가 세션을 넘어 이어져, 빠지는 것은 조합마다 맨 처음 한 번뿐이다.
- Prometheus 가 꺼져 있으면 내보내기만 실패하고 Claude Code 작업에는 영향이 없다. 그동안의 사용량은 남지 않는다.
- Prometheus 에서의 이름: `claude_code_token_usage_tokens_total`(라벨 `type`=input/output/cacheRead/cacheCreation, `model`, `query_source`, 서브에이전트면 `agent_name`,
  Skill 도구로 부른 스킬이면 `skill_name`), `claude_code_cost_usage_USD_total`, `claude_code_session_count_total`, `claude_code_active_time_seconds_total`.
  라벨에 계정 ID·이메일이 붙는다(로컬 전용이라 그대로 둔다).

읽는 법:
- **비용은 API 정가 환산 추정치다.** Pro 구독은 정액이라 청구액이 아니고, 사용 한도를 얼마나 쓰는지 비교하는 상대값이다.
- 이 저장소의 스킬은 `SKILL.md` 를 직접 읽어 수행해서 `skill_name` 이 비고 메인 대화(`query_source=main`)에 합쳐진다.
- 2026-11-27 빈 폴더(`c:\tmp`)에서 `claude -p --model haiku "1+1은?"` 한 번에 `cacheCreation` 34,003 토큰이 찍혔다 — 질문과 무관하게
  시스템 프롬프트·도구 정의만으로 드는 기본값이다. 이 저장소에서는 여기에 CLAUDE.md·MEMORY.md 가 더해진다.

## 확인한 것 (2026-11-27, `ghcr.io/berriai/litellm:main-stable`)

- 같은 알림 274건을 직접(TEI) 임베딩한 거리와 프록시 경유 거리가 쌍별 최대 0.0004 이내로 같았고, 기록 토큰이 응답 사용량과 같았다(Qwen·e5·BGE).
- `3small`·`3large` 의 프록시 계산 비용(`spend`)이 토큰 × 단가와 같았다($0.000438, $0.002844).
- 가상 키가 허용 밖 모델 호출을 거부했다.
- Prometheus 지표(`litellm_input_tokens_metric_total` 등)는 라이선스 없이 나왔다. 엔드포인트는 프록시 키가 있어야 열린다.

## 실행별 가상 키

실험 실행마다 관리 키로 가상 키를 발급해 쓴다. 키마다 허용 모델과 예산 상한을 걸어, 상한을 넘는 호출은 프록시가 막는다.
키 값은 로컬 전용이라 정해서 발급한다.

```bash
curl -s http://127.0.0.1:4000/key/generate -H "Authorization: Bearer sk-local-llm-usage" -H "Content-Type: application/json"   -d '{"key":"sk-012-run-qwen3_06b","key_alias":"012-run-qwen3_06b","models":["Qwen/Qwen3-Embedding-0.6B","gpt-4o-mini"],"max_budget":0.5}'
```

앱은 `--spring.ai.openai.base-url=http://localhost:4000 --spring.ai.openai.api-key=<가상 키>` 로 부른다. 012 의 키 5개는 specs/012 research R10 표.
