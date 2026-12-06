# HNSW 인덱스 공부 노트

> 작성: 2026-12-06. 임베딩 교체(`specs/015-embedding-qwen-switch/plan.md` P3)에서 새 컬럼 `embedding_qwen3` 에 HNSW 인덱스를 둘지 정하다가 나온 질문을 위에서 아래로 풀어 쓴 노트다.
> 이 문서는 **HNSW 가 무엇인지**, **우리 쿼리가 왜 쓰지 않는지**, **다시 확인하는 방법**을 남긴다. 숫자는 2026-12-06 로컬 복사본(알림 62,422건)에서 잰 값이다.

## 1. 풀려는 문제

벡터 하나(검색어)가 주어졌을 때 DB 에서 **가장 가까운 벡터 k개**를 찾는다. pgvector 에서는 `ORDER BY 컬럼 <=> 값 LIMIT k` 이고, `<=>` 는 코사인 거리다(0 이면 같은 방향, 클수록 멀다).

정확하게 하려면 모든 행과 거리를 계산해야 한다(전수 검사). 비용은 행 수 N × 차원 d 에 비례한다. 우리는 62,422건 × 1024차원이라 견딜 만하지만, 행이 수백만으로 늘면 느려진다.

## 2. 아이디어: 근사 검색

정확도를 조금 내주고 속도를 얻는다. "최근접"이 아니라 "거의 최근접"을 돌려주는 검색을 근사 최근접 이웃 검색(ANN)이라 한다. pgvector 의 인덱스는 두 가지다.

| 인덱스 | 방식 |
|---|---|
| IVFFlat | 벡터를 군집으로 나누고, 검색어와 가까운 군집 몇 개만 뒤진다 |
| HNSW | 벡터를 그래프로 이어 두고, 그래프를 걸어서 찾는다 |

## 3. HNSW 의 구조

이름은 Hierarchical Navigable Small World 다. 두 조각으로 나눠 보면 쉽다.

**Navigable Small World (한 층):** 각 벡터가 점이고, 가까운 벡터끼리 선으로 이어져 있다. 검색은 아무 점에서 시작해 "이웃 중 검색어에 더 가까운 점"으로 계속 옮겨 간다. 더 가까운 이웃이 없으면 멈춘다. 전수 검사와 달리 몇십~몇백 개의 거리만 계산한다.

**Hierarchical (여러 층):** 한 층만 쓰면 시작점이 멀 때 걸음이 많아진다. 그래서 층을 쌓는다. 맨 아래층에는 모든 점이 있고, 위로 갈수록 점이 듬성듬성하다. 검색은 위층에서 큰 걸음으로 대략의 위치를 잡고, 한 층씩 내려가며 다듬는다. 지도에서 나라 → 도시 → 동네로 좁히는 것과 비슷하다.

## 4. 설정값

기존 `idx_disaster_alert_embedding_hnsw`(V30·V104)는 `m = 16, ef_construction = 64` 로 만들었다. 새 컬럼 `embedding_qwen3` 에는 인덱스를 만들지 않았다(6장).

| 이름 | 뜻 | 크게 하면 |
|---|---|---|
| `m` | 점 하나에 붙일 수 있는 선의 수 | 정확해지고, 인덱스가 커지고, 만들기가 느려진다 |
| `ef_construction` | 만들 때 이웃 후보를 몇 개까지 살펴볼지 | 그래프 품질이 좋아지고, 만들기가 느려진다 |
| `hnsw.ef_search` | 검색할 때 후보를 몇 개까지 살펴볼지(기본 40, 쿼리마다 `SET` 으로 바꿈) | 정확해지고, 느려진다 |

## 5. 쓰는 규칙

- 연산자가 맞아야 한다. `vector_cosine_ops` 로 만든 인덱스는 `<=>` 쿼리에만 쓰인다. `<->`(유클리드)에는 쓰이지 않는다.
- 쿼리가 `ORDER BY 컬럼 <=> 값 LIMIT k` 모양이어야 한다. 거리를 `MIN` 같은 집계에 넣으면 인덱스를 타지 못한다.
- `NULL` 벡터는 인덱스에 들어가지 않는다. 빈 컬럼에 만든 인덱스가 16kB 인 이유다.
- `WHERE` 조건은 인덱스로 후보를 찾은 **뒤에** 걸러진다. 조건에 맞는 행이 적으면 걸러내다 결과가 k개보다 적게 나올 수 있다.

## 6. 우리 프로젝트에서는

`DisasterEventRepository.findClosestEvents` 는 이렇게 생겼다.

```sql
SELECT a.event_id, MIN(a.embedding <=> CAST(:newEmbedding AS vector)) AS min_distance
FROM disaster_alert a   -- 실제 쿼리에는 제외 유형 조건(disaster_type)이 더 있고 여기서는 줄였다
JOIN disaster_alert_region r ON r.disaster_alert_id = a.disaster_alert_id
WHERE a.event_id IN (:eventIds)          -- 시간 범위로 좁힌 후보 이벤트
  AND a.embedding IS NOT NULL
  AND LEFT(r.legal_district_code, 5) = ANY(:sigunguCodes)
GROUP BY a.event_id
ORDER BY min_distance ASC
LIMIT 3
```

HNSW 를 못 쓰는 이유가 겹쳐 있다.

1. 후보를 **이벤트 단위로 먼저 좁힌다**(`event_id IN`). 남는 행이 몇 개뿐이라 그 행만 읽어 정확하게 재는 쪽이 싸다.
2. 거리를 행마다 정렬하지 않고 `MIN` 으로 **집계**한다(5장 두 번째 규칙).
3. 지역 조건이 후보를 더 줄인다.

측정 결과(2026-12-06, 로컬 복사본 세 곳)는 이렇다.

| 인덱스 | 사용 횟수(`pg_stat_user_indexes.idx_scan`) |
|---|---|
| `idx_disaster_alert_embedding_hnsw` | 0 |
| `idx_disaster_alert_event` | 51만~92만 |

이 쿼리 모양을 P5 에서 그대로 두면 `embedding_qwen3` 의 HNSW 인덱스도 쓰이지 않는다. 채우고 나면 약 270MB(추정, 기존 1536차원 인덱스 406MB 를 1024/1536 로 비례 계산)를 차지하고, P4 에서 벡터를 쓸 때마다 그래프 삽입이 늘어난다.

그래서 새 컬럼에 인덱스를 둘지 정해야 했고, **2026-12-06 에 뺐다**(V149 는 컬럼만 추가한다).

| 선택 | 이유 | 대가 |
|---|---|---|
| **뺀다 (선택)** | 쓰는 쿼리가 없다. 디스크와 쓰기 비용을 아낀다 | 나중에 전체 검색 기능이 생기면 채워진 컬럼에 만들어야 한다(조용한 시간대 필요) |
| 둔다 | 빈 컬럼일 때 만드는 비용이 거의 없다(빈 컬럼에서 수십 ms) | 쓰이지 않는 인덱스를 유지한다 |

## 7. HNSW 가 의미 있는 경우

**필터 없이 전체에서 최근접을 찾는 쿼리**다. 예를 들면 "이 문자와 가장 비슷한 문자를 전체 기간에서 찾기"다. 이 경우에도 지역·기간 조건을 붙이면 5장의 네 번째 규칙 때문에 결과가 부족해질 수 있다. pgvector 0.8 은 이를 줄이는 반복 검색 설정을 제공한다(우리는 쓰지 않았고 효과도 재지 않았다).

## 8. 직접 확인하는 방법

로컬 복사본에서만 한다. 운영 DB 에서 하지 않는다.

```sql
-- 인덱스가 실제로 쓰였는지
SELECT indexrelname, idx_scan FROM pg_stat_user_indexes
WHERE relname = 'disaster_alert' AND indexrelname LIKE '%hnsw%';

-- 쿼리가 어느 인덱스를 타는지(위 쿼리를 EXPLAIN 으로 감싸 실행)
EXPLAIN (ANALYZE, BUFFERS) SELECT ...;

-- HNSW 가 타는 모양을 직접 만들어 보기
EXPLAIN SELECT disaster_alert_id FROM disaster_alert
ORDER BY embedding <=> (SELECT embedding FROM disaster_alert WHERE embedding IS NOT NULL LIMIT 1)
LIMIT 5;
```

세 번째 쿼리는 `Index Scan using idx_disaster_alert_embedding_hnsw` 가 나올 수 있다(로컬 복사본 62,422건에서는 나왔다). 플래너는 비용으로 계획을 고르므로 행이 적으면 `Seq Scan` 이 나올 수도 있다. 그럴 때는 5장 규칙 위반으로 판단하기 전에 행 수와 통계(`ANALYZE`)를 먼저 확인한다.

## 9. 데이터 형식: 벡터 하나는 어떻게 생겼나

재난문자 한 건(`message`)을 임베딩 모델에 넣으면 **실수 d개의 목록**이 나온다. 의미가 비슷한 문자는 이 목록이 비슷한 방향을 가리킨다.

```
"○○시 ○○동 화재 발생, 인근 주민 대피 바랍니다"
        │  임베딩 모델 (현재 OpenAI 1536차원 / 교체 후 Qwen3 1024차원)
        ▼
[ 0.0213, -0.0871, 0.0045, 0.1302, ... , -0.0219 ]     ← 실수 d개
  1번째    2번째    3번째   4번째        d번째
```

| | 지금 | 교체 후 |
|---|---|---|
| 컬럼 | `disaster_alert.embedding` | `disaster_alert.embedding_qwen3` |
| 타입 | `vector(1536)` | `vector(1024)` |
| 한 건의 크기 | 4바이트 × 1536 + 8 = 6,152바이트 | 4바이트 × 1024 + 8 = 4,104바이트 |

- 값은 4바이트 실수(float4)다. 약 2KB 를 넘는 값은 Postgres 가 TOAST 라는 별도 저장소에 두므로, 벡터는 본문 행 옆이 아니라 거기에 있다(로컬 복사본에서 본문 74MB, TOAST 471MB).
- 코드는 벡터를 **문자열**로 주고받는다. 저장은 `UPDATE ... SET embedding = CAST(? AS vector)`, 읽기는 `embedding::text` 이고 모양은 `"[0.1, 0.2, ...]"` 다(`AlertEmbeddingRepository`). 자바에 벡터 타입 필드는 없다. `DisasterAlert` 엔티티가 `embedding` 을 매핑하지 않아서 JPA validate 가 새 컬럼에 영향을 받지 않는다.
- 교체 후 Qwen3 로 만들 때는 문자 앞에 지시문(`Instruct: Given a Korean emergency alert message, ... Query: `)을 붙여서 넣는다. 지시문은 임베딩 입력에만 붙고 저장된 `message` 는 그대로다.
- 서로 다른 모델이 만든 벡터는 비교할 수 없다. 차원이 다르고, 같아도 좌표의 의미가 다르다. 그래서 새 컬럼을 따로 두고 전체를 다시 채운다(P3, P4).

## 10. 데이터 모델: 임베딩이 어디에 붙어 있나

클러스터링에 관여하는 테이블만 그렸다. 컬럼은 거리 계산과 병합 판정에 쓰는 것 위주로 골랐다.

```mermaid
erDiagram
    disaster_alert ||--o{ disaster_alert_region : "법정동 코드 (여러 지역)"
    disaster_alert ||--o{ disaster_alert_translation : "EN/JA/ZH"
    disaster_alert }o--o| disaster_events : "event_id (소속 이벤트)"
    disaster_alert }o--o| agency : "agency_id (발신기관)"
    disaster_events ||--o{ disaster_event_translation : "제목 번역"

    disaster_alert {
        bigint disaster_alert_id PK
        bigint sn UK "공공데이터 고유번호"
        text message "재난문자 본문"
        timestamp created_at "발송 시각 CRT_DT"
        string disaster_type "재난 유형"
        string emergency_level "긴급 단계"
        string alert_kind "사건/안내 (LLM 분류)"
        vector_1536 embedding "지금 쓰는 벡터"
        vector_1024 embedding_qwen3 "새 벡터 V149 비어 있음"
        bigint event_id FK "소속 이벤트"
        string event_merge_method "어떻게 합쳐졌나"
        double event_similarity_score
    }
    disaster_alert_region {
        bigint disaster_alert_id PK
        string legal_district_code PK "법정동 코드 10자리"
    }
    disaster_events {
        bigint id PK
        string event_title
        string primary_disaster_type
        string primary_region_code
        timestamp first_alert_at
        timestamp last_alert_at
        int alert_count
        int cooldown_hours "유형별 쿨다운"
        boolean is_broadcast "광역 이벤트 여부"
    }
```

한 줄로 읽으면 이렇다. **알림 여러 건이 이벤트 하나에 속하고(N:1), 알림 하나는 여러 지역을 가질 수 있다(1:N).** 벡터는 이벤트가 아니라 **알림**에 붙어 있다. 이벤트와 새 알림의 거리는 "그 이벤트에 속한 알림들 중 가장 가까운 것까지의 거리"(`MIN`)다.

### 새 알림이 이벤트에 붙는 흐름

```mermaid
flowchart TD
    A[공공데이터 API 수집] --> B[disaster_alert 저장]
    B --> C[임베딩 호출 → embedding 저장]
    C --> D{같은 시군구 · 시간 범위의<br/>후보 이벤트가 있나}
    D -- 없음 --> N[새 이벤트 만들기 SEED]
    D -- 있음 --> E[후보별 MIN 코사인 거리<br/>findClosestEvents]
    E --> F{거리 ≤ 0.15}
    F -- 예 --> M[기존 이벤트에 병합 EMBEDDING]
    F -- 아니오 --> G{거리 ≤ 0.40 이고<br/>사고성 유형}
    G -- 예 --> L[LLM 에게 같은 사건인지 묻기]
    L -- 같다 --> M2[병합 LLM_FALLBACK]
    L -- 다르다 --> N
    G -- 아니오 --> N
```

위 그림은 임베딩 경로의 큰 줄기만 그린 것이다. 실종자·동물·광역·지속형 유형과 인접 시군구 검사는 따로 처리되며, 유형별 기준의 원본은 `specs/001-event-clustering-pipeline/CLUSTERING_CRITERIA.md` 다.

교체 후에는 위 흐름의 거리 기준이 바뀐다(`0.15 → 0.191`, `0.40 → 0.361`, 근거는 `specs/012-embedding-model-selection/decision.md`).

### 우리 모델이 HNSW 에 말해 주는 것

위 흐름에서 벡터 거리를 재는 곳은 **E 한 군데**고, 그 앞 D 에서 이미 후보가 몇 개로 줄어 있다. 6장에서 본 "인덱스 없이도 싸다"는 결론이 이 구조에서 나온다.

## 11. 더 읽을 것

링크는 2026-12-06 검색 결과에서 가져왔고, 본문은 열어 읽지 않았다(요약만 확인). 아래 "확인 못 함" 표시는 주소를 직접 열어 보지 못했다는 뜻이다.

**임베딩과 좌표 공간의 감각 (9장)**
- [Google ML Crash Course: Embedding space and static embeddings](https://developers.google.com/machine-learning/crash-course/embeddings/embedding-space) — 임베딩 공간이 무엇인지 그림으로
- [LLM Embeddings Explained (Hugging Face 시각 가이드)](https://huggingface.co/spaces/hesamation/primer-llm-embedding/raw/main/src/index.html) — 주소가 `raw` 라 HTML 소스로 열릴 수 있음
- [NLP Illustrated, Part 2: Word Embeddings](https://towardsdatascience.com/nlp-illustrated-part-2-word-embeddings-6d718ac40b7d)
- [Vector spaces and teaching your computer to read (Lancaster)](https://www.lancaster.ac.uk/stor-i-student-sites/connie-trojan/2022/04/03/vector-spaces-and-teaching-your-computer-to-read/) — 학습된 임베딩의 개별 좌표는 쉽게 해석되는 개념에 대응하지 않는다고 설명

**pgvector의 HNSW 설정 (4, 5, 7장)**
- [pgvector 저장소 README](https://github.com/pgvector/pgvector) — 공식 문서. 확인 못 함(검색 결과에 없고 알려진 주소로 적음)
- [Neon: Vector search optimization](https://neon.com/docs/ai/ai-vector-search-optimization) — `ef_search`, `ef_construction`, `m` 의 효과
- [AWS: pgvector 0.8.0 의 반복 검색](https://aws.amazon.com/blogs/database/supercharging-vector-search-performance-and-relevance-with-pgvector-0-8-0-on-amazon-aurora-postgresql) — 필터가 있을 때 결과가 부족해지는 문제와 `hnsw.iterative_scan`
- [pgEdge: iterative index scans](https://docs.pgedge.com/pgvector/v0-8-5/iterative-index-scans/)

**HNSW 원리 (3장)**
- [논문: Malkov & Yashunin, 2016 (arXiv:1603.09320)](https://arxiv.org/abs/1603.09320) — 마지막에 읽는다. 2018년 IEEE TPAMI 에 실렸다
- [비판 논문: Down with the Hierarchy (2024)](https://arxiv.org/html/2412.01940v2) — 높은 차원에서는 층 구조 없이도 같은 이점이 있다는 주장. 원 논문을 읽은 뒤에

**이 저장소**
- `V30__create_disaster_event_with_embedding.sql`, `V104__alter_embedding_to_1536.sql`, `V149__add_alert_embedding_qwen3.sql`
