# 사건/비사건 분류 모델 비교

`gpt-4o-mini` 와 `gpt-6-luna` 에 같은 재난문자를 분류시켜 두 가지와 견준다.

- `stored`: 운영 DB 에 저장된 `alert_kind`. 정답이 아니라, 모델을 바꾸면 어떤 문자의 분류가 달라지는지 보는 기준이다. 저장 값이 지금과 다른 프롬프트로 만들어졌을 수 있어 `gpt-4o-mini` 도 함께 다시 부른다.
- `val`·`test`·`r`: `../datasets/` 의 사람 라벨. 재판정 라벨이 우선하고 UNSURE 는 뺀다.

프롬프트와 예시는 `src/main/resources/alert-kind/` 를 그대로 읽는다. 요청 옵션은 `AlertKindClassifier.OPTIONS` 를 옮겨 적었으므로 그쪽을 바꾸면 `PARAMS` 도 바꾼다.

## 표본 만들기

저장소 루트에서 실행한다. DB 는 읽기 전용 트랜잭션으로만 읽는다. 본문이 없는 `val`·`r` 라벨의 문자도 함께 뽑는다. 문자에 실종자 인적 사항이 있어 `sample.json` 은 git 에 올리지 않는다.

```bash
docker exec -i disaster-postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -qAt -v ON_ERROR_STOP=1' < backend/evaluation/alert-kind/export_sample.sql > backend/evaluation/alert-kind/sample.json
```

## 실행

```bash
cd backend/evaluation/alert-kind
python3 compare.py --dry-run     # 키 없이 건수와 예상 비용
python3 compare.py --limit 3     # 셋마다 3건으로 키와 호출 확인
python3 compare.py               # 전체
```

결과는 `results/summary.md` 에 남는다. 성공한 호출은 `results/calls.jsonl` 에 남아 다시 실행해도 요금이 두 번 나가지 않는다. `results/` 는 git 에 올리지 않는다.
