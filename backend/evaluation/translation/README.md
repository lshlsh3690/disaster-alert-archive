# 번역 비교

같은 재난문자 100건을 `gpt-4o`, `gpt-6-luna`, Azure Translator로 번역해 견준다. 배경과 통과 기준은 [`model-selection.md`](../../../specs/005-translation-pipeline/model-selection.md)에 있다.

## 키 준비

- **OpenAI**: API 키 1개. `gpt-4o`와 `gpt-6-luna`를 부를 수 있는 키.
- **Azure Translator**: Azure 구독이 필요하다. 포털에서 "Translator" 리소스를 만들고 가격 책정 계층은 **Free F0**, 지역은 `Global` 또는 `Korea Central`을 고른다. 만든 뒤 "리소스 관리 > 키 및 엔드포인트"에서 키와 지역을 확인한다. 구독당 F0 리소스는 1개다.

## 실행

```bash
cd backend/evaluation/translation
python3 compare.py --dry-run     # 키 없이 예상 비용
python3 compare.py --limit 3     # 3건으로 키와 호출 확인 (약 $0.02)
python3 compare.py               # 100건 (약 $0.69, Azure는 F0 무료 한도 안)
python3 compare.py --skip-azure  # Azure 키가 아직 없을 때 OpenAI 두 모델만
```

키는 실행하면 물어본다. 입력은 화면에 보이지 않고 파일에 쓰지 않는다. Azure 지역을 `Global`로 만들었다면 `global`을 입력한다.

- 성공한 호출은 `results/calls.jsonl`에 남아 다시 실행해도 요금이 두 번 나가지 않는다. 처음부터 다시 하려면 `--out`으로 다른 폴더를 준다.
- `results/summary.md`: 기계로 센 값. 모델 이름이 보인다.
- `results/report.html`: 원문과 세 번역. 모델 이름은 가려져 있고 체크박스로 켠다. **먼저 이 표를 읽고 나서 summary를 본다.**

`results/`는 git에 올리지 않는다.

## 표본

`sample.json`은 운영 DB를 읽기 전용으로 조회해 만들었다(2026-12-25). 2026년 발송분에서 유형별 개수를 정하고 `md5(id)` 순서로 뽑았다. `senderExpected`는 발신기관 대괄호의 시군구를 `legal_district_translation` 시드에서 찾은 값이다. 영어 원문이 1건 섞여 있다(BTS 공연 안내, id 50738).
