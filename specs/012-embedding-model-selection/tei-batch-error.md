# TEI 가 여러 건을 한꺼번에 받으면 엉뚱한 벡터를 돌려준 기록

**날짜**: 2026-12-05 17:31~17:58 | **관련**: [decision.md](decision.md) "임베딩 서버 선택"

## 현상

문자 여러 건을 한꺼번에 보내면 **일부** 문자의 벡터가 그 문자의 것이 아닌 값으로 돌아왔다. 오류 응답은 없었고, 길이(1024)와 크기(norm 1.0)도 정상이라 응답만 보고는 알 수 없다. 한 건씩 차례로 보낸 요청에서는 틀린 것이 없었다.

## 실행 환경

| 항목 | 값 |
|---|---|
| 장비 | 운영 맥북 Apple M2, 메모리 16GB, macOS 15.5 |
| Docker | 27.4.0, 가상머신 메모리 7.65GiB (운영 컨테이너가 약 2GiB 사용 중) |
| 이미지 | `ghcr.io/huggingface/text-embeddings-inference:cpu-arm64-1.9` |
| 이미지 digest | 시험 때 값은 기록하지 않았다. 시험 뒤 같은 태그가 가리키는 값은 `sha256:798cd7615e060a72ccbdf19aa0ada52289c6a0147490195bafaece6ce04d70f1` |
| 모델 | `Qwen/Qwen3-Embedding-0.6B` (컨테이너가 Hugging Face 에서 내려받음) |
| 컨테이너 상한 | CPU 4개, 메모리 5GB (swap 추가 없음) |
| 기준 벡터 | 같은 맥북에서 만든 float16 벡터 (sentence-transformers 6.3.0 · torch 2.15.0 · transformers 5.26.0) |

```bash
docker run -d --name tei-proto -p 127.0.0.1:8091:80 --cpus 4 --memory 5g --memory-swap 5g --oom-score-adj 1000 \
  -v tei-proto-cache:/data ghcr.io/huggingface/text-embeddings-inference:cpu-arm64-1.9 \
  --model-id Qwen/Qwen3-Embedding-0.6B --max-batch-tokens 1024 \
  --default-prompt $'Instruct: Given a Korean emergency alert message, retrieve alerts that report the same incident\nQuery: '
# 두 번째 실행은 --max-batch-requests 1 을 더했다
```

시작 로그의 경고:

```
Backend does not support a batch size > 4
forcing `max_batch_requests=4`
Invalid hostname, defaulting to 0.0.0.0
```

## 입력과 출력

입력은 재난문자 본문이다. 여기에는 본문 대신 알림 ID 를 적는다. 시험에 쓴 알림은 100건(무작위 90건 + 긴 문자 10건)이고 가장 긴 것이 159자였다.

```
POST http://127.0.0.1:8091/v1/embeddings
{"model": "q", "input": ["<문자 1>", "<문자 2>", ..., "<문자 8>"]}

200 OK
{"data": [{"index": 0, "embedding": [1024개 숫자]}, ...]}
```

응답은 `index` 순으로 정렬해 입력과 맞췄다. 기준 벡터와의 코사인 거리가 0.001 을 넘으면 틀린 것으로 셌다(정상인 것은 약 0.000006 이하).

### 첫 실행에서 틀린 것 (100건을 8건씩, 요청은 차례로)

| 알림 ID | 본문 길이 | 100건 중 순번(0부터) | 기준 벡터와의 거리 |
|---|---|---|---|
| 35403 | 90자 | 32 | 0.739 |
| 39218 | 83자 | 35 | 0.806 |

벡터 앞 5개 값:

| 알림 ID | TEI 가 돌려준 값 | 기준 벡터 |
|---|---|---|
| 35403 | 0.0249, 0.0420, -0.0121, 0.0003, -0.0278 | 0.0320, 0.0270, -0.0089, 0.0406, 0.0867 |
| 39218 | 0.0227, 0.0454, -0.0093, 0.1035, -0.0395 | -0.0081, 0.0864, -0.0037, 0.0871, 0.0860 |

같은 서버에 두 문자를 **한 건씩** 다시 보내면 각각 3번 모두 정상이었다(39218 거리 0.000003, 35403 거리 0.000006). 이 값은 첫 실행의 8건 응답과 거리 0.74~0.81 만큼 달랐다.

### 옵션 없이, 묶음 크기별 (앞의 64건, 크기별 2회)

| 한 요청의 건수 | 1회차 틀린 수 | 2회차 틀린 수 |
|---|---|---|
| 1 | 0 / 64 | 0 / 64 |
| 2 | 2 / 64 | 2 / 64 |
| 4 | 2 / 64 | 0 / 64 |
| 5 | 10 / 65 | 10 / 65 |
| 8 | 2 / 64 | 2 / 64 |
| 16 | 0 / 64 | 2 / 64 |

5건 묶음은 마지막 요청이 64번째를 넘겨 65건이다. 틀린 위치는 회차마다 같을 때도 있고 다를 때도 있었다.

### `--max-batch-requests 1` 을 준 실행

| 보낸 방법 | 틀린 수 |
|---|---|
| 100건을 8건씩 | 2 / 100 (알림 34233 거리 0.851, 38365 거리 0.891) |
| 2건씩 | 2 / 64, 0 / 64 |
| 5건씩 | 6 / 65, 6 / 65 |
| 8건씩 | 2 / 64, 2 / 64 |
| 16건씩 | 2 / 64, 2 / 64 |
| 1건 요청 64개를 8개씩 동시에 | 2 / 64 |

동시 요청은 이 옵션을 준 실행에서만 시험했다.

## 같은 시험을 통과한 서버

llama.cpp 와 Ollama 는 묶음(2·5·8·16건)과 동시 요청에서 틀린 것이 없었다. 수치는 [decision.md](decision.md) "임베딩 서버 선택".

## 알려진 버그와의 대조 (2026-12-05)

TEI 이슈 [#882](https://github.com/huggingface/text-embeddings-inference/issues/882) 는 Qwen3(와 Gemma3) 임베딩 모델을 candle CPU·Metal 경로로 돌릴 때, **함께 처리되는 입력의 토큰 길이가 모두 같으면** causal mask 가 빠져 오류 없이 틀린 벡터가 나온다는 보고다. 재현 모델에 `Qwen/Qwen3-Embedding-0.6B` 가 있고 `cpu-1.9` 이미지에서 확인됐으며, `max_batch_requests=1` 이 소용없다는 댓글도 있다. Qwen3 쪽은 [PR #883](https://github.com/huggingface/text-embeddings-inference/pull/883) 으로 고쳐져 v1.10.0 에 들어갔다.

틀린 알림의 토큰 수(지시문 포함, `Qwen/Qwen3-Embedding-0.6B` 토크나이저로 셈)를 확인하니, 아래 모두 같은 요청 안에 토큰 수가 같은 알림이 있었다.

| 100건 중 순번 | 토큰 수 |
|---|---|
| 8, 9 | 93, 93 |
| 12, 13 | 89, 89 |
| 16, 18 | 86, 86 |
| 33, 34 | 84, 84 |
| 35, 36, 37 | 93, 93, 93 |
| 38, 39 | 87, 87 |
| 46, 47 | 84, 84 |
| 56, 57 | 85, 85 |

순번 32(93토큰)도 같은 요청의 35~37과 길이가 같다. 그래서 **#882 가 원인일 가능성이 높다.**

## 한꺼번에 임베딩하는 방법에 대한 TEI 문서

- 요청 하나에 여러 문자를 담는 것은 문서에 있는 사용법이다([quick tour](https://huggingface.co/docs/text-embeddings-inference/quick_tour)). 한 요청의 건수 상한은 `--max-client-batch-size`(기본 32), 한 번에 처리하는 토큰 수는 `--max-batch-tokens`(기본 16384)다([옵션 설명](https://huggingface.co/docs/text-embeddings-inference/cli_arguments)).
- 대량 처리나 CPU 에서의 설정 안내는 읽은 문서에서 찾지 못했다.

## 확인하지 않은 것

- #882 가 원인인지의 확정. TEI 1.10 으로 같은 시험을 하지 않았고 TEI 코드도 보지 않았다.
- ARM64 용 1.10 이미지에 수정이 들어 있는지.
- 길이가 같은 짝이 있어도 틀리지 않은 경우가 있었는지, 있었다면 그 조건.
- 11-28 의 TEI 측정은 20건만 대조해 이 현상을 보지 못했다.

시험 스크립트와 벡터 파일은 저장소에 넣지 않았고, 컨테이너·이미지·모델 캐시는 지웠다.
