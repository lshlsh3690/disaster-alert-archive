# 사건/비사건 분류 모델 비교

`AlertKindEvalTool`(프로필 `alert-kind-eval`)은 운영 `AlertKindClassifier` 로 한 번에 모델 하나를 재고 결과를 파일로 남긴다. 비교는 결과 파일끼리 한다. 알림 1건당 유료 호출 1회다.

## 준비

- 라벨(`alert_kind_label` 테이블, `V157` 이 시딩)과 원문은 연결한 DB 에서 읽는다. 평가할 알림이 든 로컬 평가 사본이 필요하다. 사본에 없는 id 는 빼고 결과의 `notInDb` 에 남긴다. 운영 DB 에는 연결하지 않는다(앱이 기동하면서 Flyway 가 돈다).
- [공통 준비](../README.md#공통-준비)를 마친 `backend/` 에서 실행한다.

## 측정

```bash
./gradlew bootRun --args="--spring.profiles.active=alert-kind-eval --spring.datasource.url=$EVAL_DB \
  --alert-kind-eval.datasets=val,test,r \
  --alert-kind-eval.override=recheck \
  --alert-kind-eval.out=evaluation/alert-kind/results/luna.json"
```

다른 모델은 설정으로 바꾼다. `gpt-4o-mini` 는 `reasoning_effort` 를 받지 않아 비운다.

```bash
  --alert-kind.model=gpt-4o-mini --alert-kind.reasoning-effort= \
  --alert-kind-eval.out=evaluation/alert-kind/results/mini.json
```

결과 파일에는 모델, 호출 옵션, 프롬프트 해시, 평가 셋 해시, 문자별 정답과 모델 답(본문은 없음), 틀린 건수, 미분류, 호출 실패, 토큰이 든다. `results/` 는 git 에 올리지 않는다. `out` 경로가 이미 있으면 덮어쓰지 않고 호출 전에 멈춘다. 다시 잴 때는 이름을 바꾼다.

## 비교

```bash
./gradlew bootRun --args="--spring.profiles.active=alert-kind-eval --spring.datasource.url=$EVAL_DB \
  --alert-kind-eval.compare=evaluation/alert-kind/results/mini.json,evaluation/alert-kind/results/luna.json"
```

LLM 을 부르지 않는다. 프롬프트 해시나 평가 셋 해시가 다르면 비교하지 않고 멈춘다. 프롬프트를 고친 효과는 두 결과 파일의 건수를 직접 읽는다.

## 라벨 셋

| 이름 | 내용 |
|---|---|
| `dev` | 개발 150 |
| `val` | 검증 100 |
| `test` | 테스트 100 |
| `r` | 100 |
| `recheck` | 분류기와 어긋난 것 재판정 54. `override` 로 주면 다른 셋의 같은 알림 라벨을 덮는다 |

라벨은 `사건|특보|안내|비사건|UNSURE` 이고 특보·안내는 비사건으로 합치며 UNSURE 는 뺀다. 라벨을 더하거나 고칠 때는 새 마이그레이션을 쓴다.

## 저장된 분류와 견주기

운영에 저장된 `alert_kind` 를 라벨처럼 쓴다. 정답이 아니라, 모델이나 프롬프트를 바꾸면 어떤 문자의 분류가 달라지는지 보는 기준이다. 사람 라벨과 섞지 않고 따로 잰다. 평가 사본 DB 에 `stored` 셋을 만든다(쓰기이므로 사본에서만). 사본에 `V157` 이 적용돼 있어야 한다(앱을 그 사본에 한 번 띄우면 적용된다). 저장소 루트에서 실행한다.

```bash
psql "<평가 사본 접속 문자열>" -v ON_ERROR_STOP=1 -f backend/evaluation/alert-kind/load_stored_labels.sql
```

그다음 `--alert-kind-eval.datasets=stored` 로 측정한다.
