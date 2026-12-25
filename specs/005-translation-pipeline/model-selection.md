# 번역 모델 후보 조사

**조사일**: 2026-12-25 | **상태**: 2026-12-26 에 `gpt-6-luna` 로 결정했다(7절). 2~6절은 비교 전에 쓴 내용이다.

## 요약

- 번역 모델 `gpt-4o`는 **2027-01-14**에 OpenAI API에서 종료된다. 공식 종료 표에서 확인했다. OpenAI가 지정한 대체 모델은 `gpt-6-luna`다.
- 첫 비교는 같은 재난문자 100건으로 `gpt-4o`(기준선), `gpt-6-luna`, Azure Translator를 견준다(2026-12-25 사용자 결정). 예상 요금은 약 $0.69다.
- 우리 발송량에서는 요금보다 품질이 가른다. 싼 LLM은 월 $2 안팎이고 Azure 무료 등급은 $0이다.
- Azure Translator는 지시문을 받지 않는다. 사전 태그는 원문이나 번역문 중 하나가 영어여야 해서 ko에서 ja, zh로는 쓸 수 없다.
- 지명 주입과 용어 대조표는 첫 비교와 01-14 교체에 넣지 않는다(2026-12-25 사용자 결정, 5절).

## 1. 지금 구조

- [`OpenAiTranslationClient`](../../backend/src/main/java/com/disaster/alert/alertapi/global/translation/OpenAiTranslationClient.java)가 `gpt-4o`, 온도 0으로 부른다. 사용자 메시지 1개에 규칙과 원문을 넣는다.
- **지명 주입이나 용어 대조표는 아직 없다.** javadoc과 CLAUDE.md는 해야 할 일로만 적고 있다. 원문이 그대로 프롬프트에 들어간다.
- 알림 1건은 언어 3개에 본문과 유형을 따로 번역해 최대 6번 부른다. 유형 번역도 같은 긴 프롬프트를 쓴다.
- 이벤트 제목도 같은 클라이언트로 번역한다. 아래 요금 추정에는 넣지 않았다.
- 번역 결과는 DB에 저장한다. 모델을 바꿔도 이미 저장한 번역은 그대로다.

### 발송량

운영 DB를 읽기 전용으로 조회했다. 2025-12부터 월 505~4,493건, 본문 47,240~382,659자다. 2026년 1~12월 평균은 월 약 13.6만 자다. 언어 3개면 세 배다.

## 2. LLM 후보

가격은 100만 토큰당 달러(입력 / 출력), 표준 요금이다. 월 요금은 글자당 0.7토큰으로 가정한 **추정**이고 본문과 유형 번역을 합쳤다.

| 모델 | 가격 | 월 요금(적은 달~많은 달) | 종료 | 비고 |
|---|---|---|---|---|
| `gpt-4o` (지금) | 2.50 / 10.00 | $5 ~ $41 | 2027-01-14 | 기준선 |
| `gpt-6-luna` | 0.10 / 0.50 | $0.2 ~ $1.8 | 발표 없음 | OpenAI 지정 대체. **첫 비교 대상** |
| `gpt-5.6-luna` | 0.20 / 1.20 | $0.5 ~ $4 | 발표 없음 | 예비 |
| `gpt-6.1-terra` | 1.00 / 5.00 | $2 ~ $18 | 발표 없음 | luna가 탈락하면 |
| `claude-haiku-5-5` | 0.10 / 0.50부터 | $0.3 ~ $2.4 | 2027-10-07 전에는 종료 없음 | 새 키와 의존성, 헌법 개정이 필요. 온도를 정할 수 없다 |

`gpt-5-mini`, `gpt-5-nano`, `gpt-5.4-nano`, `gpt-4.1` 계열은 종료가 발표돼 뺐다.

OpenAI 모델을 바꿀 때 코드에서 확인할 것이 둘 있다.

- 세 후보 모두 `reasoning_effort` 기본값이 `medium`이다. `none`으로 보내야 한다. Spring AI 1.0.0에서 이 값이 실제로 전송되는지는 확인하지 않았다.
- 모델 페이지에 `temperature` 지원 여부가 없다. 비교 도구는 온도 0을 보내고, 거부하면 빼고 다시 보낸 뒤 결과에 남긴다.

## 3. 번역 전용 API

월 문자 수는 언어 3개를 합쳐 14만~115만 자다.

| API | 100만 자당 | 무료 한도 | 상시인가 | 월 요금 | 용어집 ko에서 en, ja, zh |
|---|---|---|---|---|---|
| Azure Translator | $10 (S1) | 월 200만 자 (F0) | 만료 없음 | F0면 $0, S1이면 $1.4 ~ $12 | 사전 태그는 en만. ja, zh는 Custom Translator를 학습해야 한다 |
| Google Cloud Translation (NMT) | $20 | 월 50만 자($10 크레딧, 이월 없음) | 매월 | $0 ~ $13 | Advanced에서 지원. 언어쌍 제한 문구는 없었다 |
| Google Translation LLM | 입력 $10 + 출력 $10 | 위 크레딧 적용 여부 확인 못 함 | 확인 못 함 | 최대 약 $23 | 지원 |
| Amazon Translate | $15 | 월 200만 자 | **첫 12개월만** | 이후 $2 ~ $17 | custom terminology 있음. ko, ja, zh 지원 목록은 확인 못 함. 용어 적용을 보장하지 않는다고 적혀 있다 |
| Naver Papago | 확인 못 함 | 확인 못 함 | 확인 못 함 | 계산 못 함 | 용어집 30개, 각 5,000개. 언어에 ko, en, ja, zh-CN이 있다. 번역 API의 중국어 지원은 문서끼리 맞지 않는다. 출처 표기 의무가 있다 |
| DeepL API | 확인 못 함 | 확인 못 함 | **확인 못 함** | 계산 못 함 | 태국어를 뺀 지원 언어에서 만들 수 있다고 적혀 있다. ko, ja, zh를 이름으로 확인하지 못했다 |

- DeepL의 요금 페이지는 값을 보여 주지 않았고 도움말 사이트는 자동 접근을 거부했다(403). 예전에 쓸 때는 Free가 계정당 평생 누적 한도였고, 두 키가 모두 소진돼 교체했다.
- Azure 요금은 요금 페이지에 값이 비어 있어 [공개 가격 API](https://prices.azure.com/api/retail/prices)에서 읽었다(koreacentral, USD).
- Azure v3.0은 종료 발표가 없었다. 새 버전 `2026-06-06`이 있고 v3.0과 호환되지 않는다. 비교 도구는 v3.0을 쓴다.

### 전용 API를 쓰면 잃는 것

지금 프롬프트의 규칙(대괄호 유지, ▲ 보존, "발효"의 경보 해석, 한글 잔존 금지)을 전달할 방법이 없다. DeepL에서 LLM으로 옮긴 이유 중 하나다. 결과를 보고 판단한다.

## 4. 로컬 모델

| 모델 | Q4_K_M | 라이선스 | 판단 |
|---|---|---|---|
| `Hy-MT3-7B` (Tencent) | 5.15GB | 모델 페이지 태그 Apache-2.0. LICENSE 파일은 읽지 않았다 | 번역 전용, 용어 지정 프롬프트가 있다. 로컬 1순위 |
| `TranslateGemma-4B` (Google) | 약 2.6GB (커뮤니티 파일) | Gemma 이용 약관 | 지시문과 용어집을 공식 지원하지 않는다. 카드에서 ko, ja, zh를 확인하지 못했다 |
| `Qwen3.5-4B` | 2.74GB | Apache-2.0 | 범용 모델. LLM 판사 후보와 파일을 같이 쓸 수 있다 |
| `Hunyuan-MT-7B` | | Tencent Hunyuan 약관 | **쓸 수 없다.** 약관이 한국을 사용 지역에서 제외한다 |

**이 맥북에서 가능한가.** 평가로 한 번 돌리는 것은 4B라면 시도할 만하다. 운영은 판단하지 못한다. 이 맥북은 운영 서버를 겸해 메모리가 이미 빠듯하고(judge 후보 조사의 측정), 목록 조회의 lazy 번역은 동기 호출이라 생성 속도가 응답 시간에 그대로 더해진다. 속도는 재지 않았다. 헌법의 llama.cpp 허용은 임베딩뿐이라 개정도 필요하다.

## 5. 지명 주입과 용어 대조표

javadoc은 `gpt-4o-mini`에서 두 지표가 나빠졌다고 기록한다. 동일 원문 10건에서 발신기관 한자 표기가 7/10에서 5/10으로, `폭염`의 `猛暑`가 6/6에서 2/6으로 떨어졌다. 둘 다 결정론적으로 풀 수 있다는 것이 기록된 방침이다.

**첫 비교와 01-14 교체에는 넣지 않는다(2026-12-25 사용자 결정).**

- 모델과 전처리를 같이 바꾸면 차이가 어디서 왔는지 알 수 없다.
- 시드는 법정동만 있다. 하천, 산, JC 같은 이름은 덮지 못한다.
- `중구`처럼 여러 시도에 있는 이름은 알림의 지역 코드로 골라야 한다.
- 시드를 그대로 주입하면 안 되는 값이 있을 수 있다. 일본어와 중국어에 옛 한자와 번체가 섞여 있고(`中區`, `蘆原区`), 곡성군은 `谷成郡`으로 틀려 있다. 전체는 점검하지 않았다. 비교 도구는 채점할 때만 이 차이를 같게 본다.

비교 결과에서 새 모델의 발신기관 지명이나 용어가 기준선보다 나쁘면, 그때 같은 100건으로 주입을 켠 조건을 하나 더 돌린다. 발신기관 지명만 먼저 주입하는 것이 가장 작은 범위다.

## 6. 비교 방법

도구와 표본은 [`backend/evaluation/translation/`](../../backend/evaluation/translation/README.md)에 있다.

- 표본 100건. 2026년 발송분에서 유형별 개수를 정해 뽑았다. 전부 발신기관 대괄호가 있고 87건은 시드로 지명을 확인할 수 있다. 실종 문자는 들어 있지 않다.
- 세 방식 모두 원문을 그대로 받는다. LLM에는 운영 프롬프트를 Java 소스에서 읽어 쓴다.
- 기계로 세는 것: 한글 잔존, 형식 실패(빈 응답, 길이, 대괄호와 ▲ 개수), 용어 일치, 발신기관 지명 일치.
- 사람이 보는 것: 원문과 세 번역을 나란히 놓은 표. 열 순서를 행마다 섞고 모델 이름을 가린다.

### 통과 기준

실행 전에 확정했다(2026-12-25 사용자 결정). 결과를 보고 바꾸지 않는다.

새 방식은 `gpt-4o`보다 다음이 모두 나쁘지 않아야 한다.

1. 한글 잔존과 형식 실패 수.
2. 용어 일치와 발신기관 지명 일치. 세 언어를 합쳐 차이 3건까지는 같다고 본다. 한 방식이라도 호출이 실패한 칸은 셋 다 세지 않는다.
3. 불일치로 표시된 행과 표본을 `sha256(id)` 순으로 늘어놓은 앞 20건을 사람이 읽어 뜻이 틀린 번역이 더 많지 않아야 한다.

ja, zh를 읽을 수 있는 사람이 없으면 3번은 영어만 확실하다. 100건과 1회 실행으로는 작은 차이를 가릴 수 없다.

## 7. 비교 결과와 결정

2026-12-25 에 `gpt-4o` 와 `gpt-6-luna` 를 100건, 3개 언어로 돌렸다. Azure Translator 는 키가 없어 뺐다. 둘 다 300회 모두 성공했고 실제 요금은 합계 약 $0.44 였다.

| 기준 | `gpt-4o` | `gpt-6-luna` | 판정 |
|---|---|---|---|
| 한글 잔존 | 1 | 0 | 통과 |
| 형식 실패 | 0 | 1 (전각 대괄호 `［］`) | 1건 미달 |
| 용어 일치 | 211/219 | 206/219 | 5건 차이, 허용 3건 초과 |
| 발신기관 지명 일치 | 214/261 | 260/261 | 통과 |
| 사람 읽기(불일치 행과 고정 20건, Claude 가 읽음) | | 뜻이 틀린 번역이 더 많지 않음 | 일본어, 중국어는 사람 확인이 아니다 |

발신기관 지명 값은 채점 도구가 호환용 한자를 정규화하고 `德`과 `徳`을 같게 보도록 고친 뒤의 것이다. 시드에 `麟`(U+F9F3) 같은 호환용 한자가 섞여 있다.

**결정(2026-12-26, 사용자): `gpt-6-luna` 로 바꾼다.** 일본어 번역 전체가 중국어로 나온 사례(id 158505) 때문에 가나 검사와 재호출을 넣었다. 저장된 `gpt-6-luna` 일본어 결과 100건 중 이 검사에 걸리는 것은 그 1건이다. 일본어 문장에 중국어 단어만 섞인 응답은 잡지 못한다.

교체한 코드로 실제 API 를 불러 확인했다(2026-12-26, 약 $0.002). 고정 원문의 EN/JA/ZH 와 158505 의 JA 는 모두 정상이었다. 158505 일본어를 재호출 없이 10번씩 불렀다.

| 설정 | 가나 없는(중국어) 결과 |
|---|---|
| `reasoning_effort` `none`, `temperature` 0 | 0/10 |
| `reasoning_effort` `low`, `temperature` 기본값 1 | 6/10 |

`none` 이 아니면 `temperature` 0 은 400 으로 거절된다. 그래서 두 줄은 설정 두 가지가 함께 달라 원인을 하나로 가를 수 없다. `reasoning_effort` 를 올릴 때는 일본어를 다시 확인해야 한다.

## 8. 확인하지 못한 것

- DeepL API와 Papago의 요금, 무료 한도.
- DeepL과 Amazon의 ko, ja, zh 용어집 지원 목록.
- 새 모델들의 한국어 번역 품질에 대한 공개 근거. 찾지 않았다.

## 9. 출처

2026-12-25에 확인했다. 웹 페이지는 보조 에이전트가 읽어 옮겼으니 결정에 쓰기 전에 원문을 다시 본다.

| 내용 | 출처 |
|---|---|
| OpenAI 종료, 가격, 모델 | https://developers.openai.com/api/docs/deprecations , https://developers.openai.com/api/docs/pricing , `https://developers.openai.com/api/docs/models/<모델 id>` |
| Claude 가격, 종료 | https://platform.claude.com/docs/en/models/haiku-5-5/overview , https://platform.claude.com/docs/en/about-claude/model-deprecations |
| Azure | https://azure.microsoft.com/en-us/pricing/details/translator/ , https://learn.microsoft.com/en-us/azure/ai-services/translator/text-translation/reference/v3/translate , https://learn.microsoft.com/en-us/azure/ai-services/translator/service-limits , https://learn.microsoft.com/en-us/azure/ai-services/translator/text-translation/how-to/use-dynamic-dictionary |
| Google | https://cloud.google.com/translate/pricing , https://docs.cloud.google.com/translate/docs/advanced/glossary |
| Amazon | https://aws.amazon.com/translate/pricing/ , https://docs.aws.amazon.com/translate/latest/dg/creating-custom-terminology.html |
| Papago | https://guide.ncloud-docs.com/docs/papagotranslation-spec , https://guide.ncloud-docs.com/docs/papagotranslation-use-glossary |
| DeepL | https://developers.deepl.com/docs/customize/managing-glossaries.md , https://developers.deepl.com/docs/languages/using-the-languages-api.md |
| 로컬 모델 | https://huggingface.co/tencent/Hy-MT3-7B-GGUF , https://huggingface.co/tencent/Hunyuan-MT-7B/resolve/main/License.txt , https://huggingface.co/google/translategemma-4b-it , https://huggingface.co/mradermacher/translategemma-4b-it-GGUF , https://huggingface.co/Qwen/Qwen3.5-4B |
| 로컬 모델 파일 크기와 장비 상태 | judge 후보 조사 문서(별도 브랜치의 `specs/judge-candidate-selection/candidate-selection.md`) |
