# 임베딩을 qwen 으로 교체하는 계획

**작성**: 2026-12-06 | **근거**: [012 decision.md](../012-embedding-model-selection/decision.md)

## 바뀌는 것

임베딩을 `text-embedding-3-small`(1536차원, OpenAI)에서 `Qwen3-Embedding-0.6B`(1024차원, 운영 맥북의 llama.cpp)로 바꾼다. 거리 기준은 바로 병합 0.15 → 0.191, LLM에게 다시 묻는 최대 거리 0.40 → 0.361, 동물 문자 `similarity-floor` 0.6 → 0.801(거리 0.199). 채팅(분류·폴백·판사)과 번역은 OpenAI 그대로다. LLM 호출 측정 도구(LiteLLM·Langfuse)는 이 계획에 없다.

## 순서와 의존

| 순서 | PR | 내용 | 기다리는 것 | 병합 전 사용자 검토 |
|---|---|---|---|---|
| 1 | P1 | 헌법의 임베딩 조항 개정 | 없음 | |
| 2 | P2 | llama.cpp 컨테이너를 운영에 추가 (백엔드는 아직 안 씀) | 없음 | 필요 |
| 3 | P3 | 1024차원 새 컬럼 | 없음 | 필요 |
| 4 | P3b | 수집을 켜고 끄는 설정 | 없음 | 필요 |
| 5 | P4 | 지시문 파일과 채우기 스크립트, 운영 채우기 실행 | P2, P3 | 필요(운영 DB 쓰기) |
| 6 | P5 | 백엔드 전환 | P1, P3b, P4 의 채우기 완료 | 필요 |
| 7 | P6 | 옛 컬럼과 수집 끄기 설정 삭제 | P5 뒤 2주 이상 문제 없음 | 필요 |

P1·P2·P3·P3b 는 `develop` 에서 각각 분기한다. P2·P3·P3b·P4 는 병합하면 배포되므로 00:30~01:30 을 피한다.

## 설계

- **새 컬럼 `embedding_qwen3 vector(1024)`.** 옛 `embedding` 은 되돌리기용으로 둔다. V104 처럼 같은 컬럼을 비우고 바꾸면 채우는 25시간 동안 클러스터링이 멈춘다.
- **지시문은 파일 하나** `backend/src/main/resources/embedding/instruction.txt`. 백엔드와 채우기 스크립트가 같은 파일을 읽는다.
- **임베딩 주소만 분리.** `spring.ai.openai.embedding.base-url`·`api-key: none`, `dimensions` 삭제. `api-key` 를 빼면 OpenAI 키가 llama.cpp 로 간다(2026-12-06 가짜 서버로 확인).
- **컨테이너**: 이미지 digest 와 모델 파일 SHA-256 은 012 decision.md "고정한 구성", `mem_limit: 3g`·`memswap_limit: 3g`(스왑 없음), CPU 4개, `restart: unless-stopped`, healthcheck(`/health`)와 autoheal. 모델 파일(1.2GB)은 저장소 밖 호스트 경로를 읽기 전용으로 붙인다.

## 정할 것 (기본안대로 진행하며, 다르면 알려 주세요)

1. 지난 이벤트는 다시 클러스터링하지 않는다.
2. llama.cpp 가 멈춘 동안의 알림은 지금처럼 미배정으로 남고 00:30 검사가 센다. 자동 재시도는 만들지 않는다.
3. P5 의 재클러스터링 검증은 LLM 호출 비용이 든다. 실행 전에 추정액을 알리고 승인을 받는다.
4. 전환과 되돌리기 동안 수집 전체를 멈춘다(2026-12-06 사용자 결정). 그동안 **새 재난문자의 푸시 알림도 늦어진다.** 재난문자가 몰리는 때를 피해 실행한다. 클러스터링만 멈추는 방식은 건너뛴 알림을 나중에 묶는 코드가 더 필요해 택하지 않았다.

---

## P1. 헌법 개정

- [x] 의존: 없음
- [x] 파일: `.specify/memory/constitution.md`
- [x] 변경: "Spring AI 경유 OpenAI, 1536차원"을 "채팅은 OpenAI, 임베딩은 Spring AI 의 OpenAI 호환 규격으로 자체 llama.cpp(1024차원)"로 바꾸고 개정 사유·버전을 적는다
- [x] 보이는 결과: 헌법이 P5 의 구성과 모순되지 않는다
- [x] unit: 해당 없음(문서)
- [x] live: 해당 없음(문서)
- [x] perf: 해당 없음(문서)

## P2. llama.cpp 컨테이너

- [x] 의존: 없음
- [x] 파일: `docker-compose.prod.yml`(서비스 `llama`, 컨테이너 `disaster-llama`), `docker-compose.dev.yml`(서비스·컨테이너 `llama`, 프로필 `llama`), `.github/workflows/deploy.yml`, `.env.example`(`LLAMA_MODEL_DIR`)
- [x] 변경: 서비스 `llama` 추가. 포트는 운영 `127.0.0.1:8081`, 개발 `127.0.0.1:8082` 에만 연다(8080 은 로컬 개발 백엔드가 쓰고, 운영 맥북에서 둘이 함께 뜰 수 있다). 지금 배포는 `--no-deps backend frontend` 만 올리므로 그 다음에 `up -d --no-deps llama` 를 더한다(강제 재생성 없음)
- [x] 병합 전: 운영 `.env` 에 `LLAMA_MODEL_DIR`(모델 파일이 든 호스트 폴더)를 적는다. 없으면 배포의 llama 단계가 실패한다(backend/frontend 는 그 전에 배포된다)
- [x] 보이는 결과: 운영에 `llama` 컨테이너가 healthy 로 뜨고, 백엔드는 여전히 OpenAI 를 쓴다
- [x] unit: `docker compose config` 통과(`LLAMA_MODEL_DIR` 이 있을 때와 없을 때 모두)
- [ ] live: 운영 compose 네트워크에서 1건·8건·동시 8개를 보내 1024차원이 온다
- [x] live: **Spring AI 1.0.0 을 이 서버에 붙여** `embed(String)`·`embed(List)` 가 1024차원을 돌려준다
- [x] live: 컨테이너 안의 서버 프로세스가 끝나면 자동으로 다시 healthy
- [ ] perf: 지표는 운영 API 응답 시간 p95 와 컨테이너 메모리. 병합 전 기준을 먼저 잰다. p95 가 기준의 1.5배를 넘거나 메모리가 2.5GiB 를 넘으면 실패(병합 전 기준 2026-12-07 09:29, 프런트 컨테이너에서 백엔드로 읽기 요청을 순서대로 40번씩: `/api/v1/events?size=20` p50 12.3ms·p95 31.3ms, `size=1` p50 5.7ms·p95 7.9ms. 운영 컨테이너 메모리 합계 약 1.3GiB, Docker 가상머신 7.65GiB. 병합 전 시험의 llama 메모리 최대 1.67GiB)

**체크하지 않은 두 항목**: 운영 네트워크에서 동시 요청 8개는 보내지 않았다(8건 묶음은 P4 채우기에서 확인). 병합 뒤 운영 API p95 를 잰 기록이 없다.

**계획과 달라진 것** (2026-12-07 병합 전 시험. 운영과 겹치지 않게 따로 띄운 compose 프로젝트 `llama-test` 에서 했다)
- `${LLAMA_MODEL_DIR:?}` 는 쓰지 않았다. compose 는 명령에 준 서비스만이 아니라 파일 전체를 치환해서, 값이 없으면 배포의 `build backend frontend` 와 개발의 `up postgres redis` 까지 실패한다. 대신 없는 경로 `/LLAMA_MODEL_DIR-not-set` 를 기본값으로 두고 `create_host_path: false` 로 붙여, llama 컨테이너만 `bind source path does not exist` 로 만들지 못한다.
- `docker kill` 은 Docker 가 수동 정지로 쳐서 `restart: unless-stopped` 도 autoheal 도 다시 띄우지 않는다(exited 137 로 2분 넘게 남았다). 서버 프로세스가 스스로 끝나면(`SIGTERM` 으로 시험) 1초 안에 다시 뜨고 약 12초 뒤 healthy 다. 메모리 초과로 죽는 경우와 autoheal 이 unhealthy 컨테이너를 재시작하는 경우는 시험하지 않았다.
- 라벨 알림의 벡터를 012 기준 벡터와 견주는 항목은 P2 에서 뺐다. 기준 벡터(`~/code/012-confirmation/embed/vec/qwen/`)는 있지만 본문은 DB 에서 읽어야 한다. P4 의 운영 복사본 200건 비교가 같은 것을 본다. 이미지 digest·모델 파일 SHA-256·실행 옵션은 012 가 기준 벡터와 견준 "고정한 구성"과 같다.
- Spring AI 1.0.0 은 가짜 서버가 아닌 실제 서버에서도 1024차원을 받았다. `embedding.api-key: none` 이면 `Authorization: Bearer none` 이 가고 공통 `api-key` 는 가지 않았다. 본문은 `{"input":[...],"model":"text-embedding-ada-002"}` 이고 `dimensions` 는 없다. 모델 이름을 설정하지 않으면 이 기본값이 가는데 llama.cpp 는 무시한다.

## P3. 새 컬럼

- [x] 의존: 없음
- [x] 파일: `backend/src/main/resources/db/migration/V149__add_alert_embedding_qwen3.sql`(V148 은 열린 PR #363 이 쓴다. `flyway.out-of-order: true` 라 어느 쪽이 먼저 병합돼도 둘 다 적용된다)
- [x] 변경: `embedding_qwen3 vector(1024)` 컬럼. HNSW 인덱스는 만들지 않는다(2026-12-06 결정 — 우리 쿼리는 후보를 `event_id` 로 먼저 좁혀 `MIN` 으로 재서 기존 HNSW 인덱스도 쓰이지 않았다. 근거는 `docs/runbooks/hnsw-study.md` 6장. 전체에서 최근접을 찾는 쿼리가 생기면 그때 추가한다)
- [x] 보이는 결과: 컬럼이 비어 있고 기존 동작은 같다
- [x] unit: 빈 DB 와 V147 까지 적용한 DB 에서 Flyway 통과, JPA validate 통과
- [x] live: 운영 배포 뒤 컬럼 존재, 새 알림이 평소처럼 클러스터링됨
- [x] perf: 지표는 마이그레이션 시간. 운영 복사본에서 먼저 재고 10초를 넘으면 실패

## P3b. 수집을 켜고 끄는 설정

P5 와 따로 두는 이유는 P5 를 revert 해도 이 설정이 남아야 하기 때문이다. 전환에만 쓰는 임시 설정이라 **P6 에서 지운다**(2026-12-06 사용자 지시).

- [x] 의존: 없음
- [x] 파일: `DisasterFetchScheduler`, `application.yml`, `.env.example`, `CLAUDE.md`
- [x] 변경: `disaster-alert.fetch.enabled: ${DISASTER_ALERT_FETCH_ENABLED:true}`. 이 줄은 기본값 true 를 주려고 둔다. `.env` 에 값을 비워 두면 기본값이 쓰이지 않고 기동이 실패한다. 꺼져 있어도 관리자 수동 수집 API 는 "트리거 완료"로 응답하므로 `warn` 로그로 확인한다. false 면 수집 주기마다 아무것도 하지 않고 `warn` 로그를 남긴다
- [x] 보이는 결과: 기본값에서는 동작이 같다
- [x] unit: false 면 공공데이터 API 를 부르지 않고, 설정이 없으면 수집한다
- [x] live: 스케줄러는 `prod` 프로필에서만 돌아(`SchedulingConfig`) 로컬 기동으로는 두 값이 구분되지 않는다. 환경변수 이름이 설정에 연결되는지는 테스트로 보고, 운영 배포 뒤 수집이 계속되는지 확인한다. 끈 상태의 운영 확인은 P5 전환 순서에서 한다
- [x] perf: 해당 없음

## P4. 채우기 스크립트와 실행

- [x] 의존: P2, P3
- [x] 파일: 채우기 스크립트(저장소 밖), `backend/src/main/resources/embedding/instruction.txt`(P5 에서 추가)
- [x] 실행 위치: 운영 Postgres 는 호스트에 포트가 없으므로(`docker-compose.prod.yml`) 스크립트는 운영 compose 네트워크 안의 컨테이너에서 실행한다
- [x] 변경: `embedding_qwen3 IS NULL` 인 알림을 8건씩 llama.cpp 로 보내 저장한다. 중단해도 다시 실행하면 이어서 한다. 다른 컬럼은 쓰지 않는다
- [x] 보이는 결과: 본문이 있는 알림 전부에 새 벡터가 있다
- [x] unit: 가짜 서버로 이어하기, 응답 순서(index) 맞춤, 차원이 1024 가 아니면 중단
- [x] live: 운영 복사본 200건 → 012 의 llama 벡터와 거리 0.001 이하. 그 뒤 운영 실행(백업 확인, 사용자 승인)
- [x] live: 끝난 뒤 NULL 0건(본문 없는 것 제외), 무작위 100건을 다시 임베딩해 저장값과 일치
- [x] perf: 지표는 건당 시간과 실행 중 운영 API p95. 측정 기준은 건당 1.5초(약 25시간). 3초를 넘거나 p95 가 기준의 1.5배를 넘으면 중단

**실행 결과** (2026-12-07)
- 채우기 스크립트는 전환 때만 쓰는 것이라 저장소에 올리지 않는다(사용자 결정). 지시문 파일은 P5 에서 넣는다.
- 운영 DB 를 `pg_dump` 로 뜨고 복원을 확인한 뒤 실행해 당시 알림 64,424건을 모두 채웠다. 건너뛴 알림 0건, 운영 llama 로 100건을 다시 계산한 최대 거리 0.0000020.
- 운영 llama(CPU)는 초당 약 0.55건(약 31시간)이었다. IDE·브라우저를 닫고 맥북 GPU(Homebrew llama.cpp, 같은 모델 파일과 `-ub 1024`)로 바꾸니 초당 약 12건이었다. 두 벡터의 거리는 최대 0.000002 였다.
- 그 뒤 수집된 알림은 새 벡터가 없다. P5 전환 순서에서 마저 채운다.

## P5. 백엔드 전환

- [x] 의존: P1, P3b, P4 의 채우기 완료
- [x] 파일: `application.yml`(`clustering.merge-max-distance` 키는 지금 없어 추가한다), `EventClusteringService`(호출 223·567·587행을 지시문을 붙이는 메서드 하나로), `DisasterEventRepository`(거리 식 6곳과 `embedding IS NOT NULL` 조건 4곳. 조건을 옛 컬럼에 두면 전환 뒤 알림이 후보에서 빠진다), `AlertEmbeddingRepository`, `AssignmentReader`, `ClusteringDailyCheckService`, `EventClusteringBackfillTool`, 관련 테스트의 1536 고정값, `CLAUDE.md`, `.env.example`, `CLUSTERING_CRITERIA.md`
- [x] 변경: 새 컬럼·새 주소·새 거리 기준을 **한 PR 에서 함께** 바꾼다. 백필 묶음 500 → 8(500건은 10~13분, 그동안 `@Transactional` 이 열린다). Spring AI 요청 시간 제한을 확인해 명시한다
- [x] 보이는 결과: 새 알림이 llama.cpp 벡터와 새 기준으로 묶인다
- [x] unit: 지시문이 붙어 나가는지, 임베딩 서버 실패 때 수집이 계속되는지, 기존 클러스터링 테스트 통과
- [x] live: 운영 복사본을 이 브랜치로 재클러스터링해 라벨 쌍 272개의 과소+과병합 합이 현재 설정보다 늘지 않는다. 012 는 쌍 거리만 확인했고 같은 이벤트에 드는지는 보지 않았다
- [x] live: 아래 "전환 순서"대로 실행. 수집을 켠 뒤 첫 새 알림에 새 벡터와 이벤트가 있고, 01:00 채점과 00:30 검사가 정상
- [x] perf: 지표는 알림 1건 클러스터링 시간 p95. 병합 전 `develop` 에서 먼저 잰다. 5초를 넘으면 실패(수집은 1분마다 돌고 임베딩은 동기 호출)

**전환 순서** (새 백엔드는 새 컬럼이 다 채워지기 전에 알림을 처리하지 않는다)
1. 채우기 스크립트를 실행해 밀린 것을 줄인다.
2. 수집을 끈다(P3b). **운영 로그에 "수집 꺼짐" `warn` 이 찍히는 것을 확인한 뒤** P5 를 병합해 배포한다.
3. 채우기 스크립트를 다시 실행하고 NULL 0건(본문 없는 것 제외)을 확인한다.
4. 수집을 켠다. 멈춘 동안의 알림은 다음 수집 때 들어온다. 수집은 오늘 날짜만 가져오므로 **멈춘 채 자정을 넘기지 않는다.**

**되돌리기 순서**
1. 수집을 끈다(`.env` 의 설정을 바꾸고 `backend` 를 다시 만든다. 켤 때도 같다).
2. P5 를 revert 해 배포한다.
3. 전환 뒤 들어온 알림의 옛 컬럼을 `EventClusteringBackfillTool` 의 임베딩 전용 실행(`--backfill.embed-only=true`)으로 채운다(OpenAI, 유료 소액). NULL 0건을 확인한다. 운영 서버의 레포 루트(`docker-compose.prod.yml`·`.env` 가 있는 곳)에서, 2의 배포가 끝난 이미지로 일회성 컨테이너를 띄운다:

   ```bash
   docker compose -f docker-compose.prod.yml run -d --rm --no-deps \
     -e SPRING_PROFILES_ACTIVE=backfill \
     --entrypoint sh backend -c 'java $JAVA_OPTS -jar app.jar --backfill.embed-only=true'
   docker logs -f <위 명령이 출력한 컨테이너>   # 'embed-only 완료: 저장=N, 오류=0' 을 확인한 뒤
   docker stop <컨테이너>
   docker exec -it disaster-postgres psql -U <POSTGRES_USER> -d <POSTGRES_DB> \
     -c "SELECT count(*) FROM disaster_alert WHERE embedding IS NULL AND message IS NOT NULL AND message <> '';"
   ```

   - `SPRING_PROFILES_ACTIVE` 에 `prod` 를 넣지 않는다. 넣으면 이 컨테이너에서도 수집·푸시 스케줄러가 돈다(`SchedulingConfig`).
   - 끝나도 JVM 이 내려가지 않아 `docker stop` 으로 끝낸다. `--spring.main.web-application-type=none` 으로 웹 서버를 빼면 Spring Security 설정이 MVC 를 찾지 못해 기동이 실패한다(2026-12-07 로컬 확인). `backfill` 프로필은 포트 0 으로 뜬다.
   - 운영 `disaster-backend` 안에서 `docker exec` 로 돌리지 않는다. 일회성 컨테이너라야 `docker stop` 으로 이 작업만 끝낼 수 있다.
   - 확인한 것: `SPRING_PROFILES_ACTIVE=backfill java -jar app.jar --backfill.embed-only=true` 형태가 P5 코드로 로컬 복사본 DB·로컬 llama 에서 돌고 `embed-only 완료` 를 찍는다. 확인하지 않은 것: `docker compose run` 감싸기, 되돌린 코드(OpenAI 로 옛 컬럼 채우기)로 실행한 결과. 운영에서 처음 돌린다.
4. 수집을 켠다. 채우는 동안 도착한 알림은 처리하지 않고 두었다가 이때 들어온다. 자정 전에 끝낸다.

전환 중에 만들어진 이벤트 배정은 되돌리기로 바뀌지 않는다.

**병합 전 검증 결과** (2026-12-07, 통과)
- 라벨 272쌍(채점 224: 같은 사건 143, 다른 사건 81). 로컬 평가 사본 두 개를 지금 코드로 재클러스터링했다. 새 설정의 벡터는 012 의 sentence-transformers 벡터다(llama.cpp 와의 쌍 거리 차이 최대 0.00092).

| 설정 | 과소병합 | 과병합 | 합 | 리포트 |
|---|---|---|---|---|
| 지금(`develop`, 3small 0.15/0.40) | 14 | 9 | 23 | [리포트](../../backend/evaluation/reports/2026-11_2026-12-07-p5-3small-current.md) |
| 새(qwen 0.191/0.361) | 6 | 11 | 17 | [리포트](../../backend/evaluation/reports/2026-11_2026-12-07-p5-qwen-switch.md) |

- 알림 1건 처리 시간(격리한 llama.cpp, CPU 4개·3GiB, 최근 사건 알림 100건): 중앙값 1.5초, p95 3.08초, 최대 4.55초. 오류 0건. DB 는 로컬 Postgres 라 운영 값과 다를 수 있다.

**전환 결과** (2026-12-08)
- PR #380 을 병합해 09:38 에 배포했다. 수집은 08:54~09:43 에 껐고 그 사이 새 재난문자는 없었다.
- 전환 시점에 새 벡터가 빈 알림 0건(본문 있는 것, 전체 64,435건).
- 2026-12-11 12:11 확인: 전환 뒤 사건 알림 26건이 모두 배정, 백엔드 ERROR 0건, 12-08~10 구조 검사의 미배정 0건. 벡터가 없는 1건은 실종자 경로(임베딩을 만들지 않는다).
- p95 3.08초는 병합 전 이 브랜치로 로컬에서 잰 값이다. `develop` 코드의 기준값은 따로 재지 않았다.

## P6. 옛 컬럼과 수집 끄기 설정 삭제

- [ ] 의존: P5 배포 뒤 2주 이상 문제 없음
- [ ] 파일: 새 마이그레이션
- [ ] 변경: `embedding` 컬럼과 그 인덱스를 지운다
- [ ] 변경: P3b 의 수집 끄기 설정을 지운다(`DisasterFetchScheduler`, `application.yml`, `.env.example`, `CLAUDE.md`, `DisasterFetchSchedulerSwitchTest`, 운영 `.env` 의 `DISASTER_ALERT_FETCH_ENABLED`). P5 를 되돌릴 일이 없어진 뒤라 필요 없다
- [ ] 보이는 결과: 되돌리기는 백업에서만 가능해진다
- [ ] unit: Flyway 통과, 옛 컬럼을 참조하는 코드 0건
- [ ] live: 배포 뒤 새 알림 클러스터링 정상
- [ ] perf: 해당 없음
