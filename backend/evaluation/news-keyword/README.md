# 뉴스 핵심어 모델 비교

기타 유형 사건 30건에서 `gpt-4o-mini` 와 `gpt-6-luna` 가 뽑는 검색 핵심어를 나란히 놓는다. 정답 라벨은 없고 사람이 읽고 적절한 건수를 센다.

저장소 루트에서 표본을 만든다. 본문은 git 에 올리지 않는다.

```bash
docker exec -i disaster-postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -qAt -v ON_ERROR_STOP=1' < backend/evaluation/news-keyword/export_sample.sql > backend/evaluation/news-keyword/sample.json
```

```bash
cd backend/evaluation/news-keyword
python3 compare_keywords.py --dry-run
python3 compare_keywords.py            # results.md
```
