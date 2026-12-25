package com.disaster.alert.alertapi.global.translation;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * 재난문자 본문/유형·이벤트 제목 번역 클라이언트 (OpenAI).
 *
 * <p>DeepL(Free)을 대체한다. DeepL Free 는 계정당 <b>평생 누적</b> 한도라 소진되면 리셋되지 않아
 * 예비 키까지 모두 막히면 번역이 영구적으로 멈춘다(실제로 운영에서 두 키가 모두 456 Quota
 * exceeded 로 막혔다). 또 번역 지시를 줄 수 없어 재난문자 특유의 표기 — 붙여 쓴 행정 용어
 * ("산사태취약지역"), 경보 용어의 다의어("발효"), ▲·· 기호 불릿, 대괄호 발신 기관 표기 — 를
 * 다루기 어려웠다. 프롬프트로 이 규칙들을 직접 규정할 수 있는 LLM 으로 옮긴다.
 *
 * <p><b>임베딩·클러스터링과는 무관하다.</b> {@code EventClusteringService} 는 한국어 원문
 * ({@code disaster_alert.message})만 임베딩하므로, 번역 엔진 교체가 벡터·코사인 유사도·이벤트
 * 클러스터링·위험도 점수에 영향을 주지 않는다.
 *
 * <p>{@code ChatClient.Builder} 를 주입받아 빌드하는 방식은 {@code LlmRiskProfiler(2026-11-05 삭제됨)} 와 동일하다
 * (Spring AI 1.0 은 {@code ChatClient} 빈을 자동 생성하지 않는다).
 */
@Slf4j
@Component
public class OpenAiTranslationClient {
    /**
     * 번역만 {@code gpt-6-luna} 를 쓴다(LLM 판정은 {@code gpt-4o-mini}).
     *
     * <p>이전 모델 {@code gpt-4o} 는 2027-01-14 에 OpenAI API 에서 종료된다. 2026-12-25 에 재난문자 100건을
     * 3개 언어로 번역해 비교했다(각 300회, 기계 확인).
     * <ul>
     *   <li>발신 기관 지명 일치 : {@code gpt-4o} 214/261 -> {@code gpt-6-luna} 260/261</li>
     *   <li>재난 용어 일치 : 211/219 -> 206/219</li>
     *   <li>한글 잔존 : 1 -> 0, 형식 실패 : 0 -> 1(전각 대괄호)</li>
     * </ul>
     * 용어와 형식은 미리 정한 통과 기준에 조금 못 미쳤고, 알고 바꿨다(2026-12-26). 일본어 번역이 중국어로
     * 나온 사례가 있어 {@link #isJapaneseWithoutKana} 로 막는다. 기준과 후보는
     * {@code specs/005-translation-pipeline/model-selection.md}.
     */
    private static final String MODEL = "gpt-6-luna";
    private static final String REASONING_EFFORT = "none";            // 기본값 medium 은 출력 요금과 지연이 는다
    private static final int KANA_CHECK_MIN_LENGTH = 20;              // 이보다 짧은 JA 는 한자만으로 정상일 수 있다
    /**
     * 가나(히라가나·가타카나) 한 글자.
     *
     * <p>예 : "強風です" -> 있음, "大雨・洪水警報" -> 없음(가운뎃점은 가나가 아니다)
     */
    private static final Pattern KANA = Pattern.compile("[\\p{IsHiragana}\\p{IsKatakana}]");
    private static final double TEMPERATURE = 0.0;                    // 결정적 출력을 요청하는 온도 (재현성 보장은 아님)
    private static final int MAX_LENGTH_RATIO = 6;                    // 원문 길이의 이 배수를 넘으면 설명 혼입으로 보고 버림
    private static final int MIN_LENGTH_ALLOWANCE = 60;               // 이 길이까지는 길이 가드를 적용하지 않음

    private static final Map<String, String> LANGUAGE_NAMES = Map.of( // 언어 코드 → 프롬프트용 언어 이름 (SupportedLanguage와 같은 집합)
            "EN", "영어",
            "JA", "일본어",
            "ZH", "중국어 간체"
    );

    private final ChatClient chatClient;                              // OpenAI 호출 클라이언트

    public OpenAiTranslationClient(ChatClient.Builder chatClientBuilder) {
        this.chatClient = chatClientBuilder.build();
    }

    /**
     * @param targetLang {@link SupportedLanguage#getDbCode()} 대문자 코드 (예: "JA")
     *
     * <p>일본어 결과에 가나가 없으면 한 번 다시 부르므로 호출은 최대 2번이다.
     * @return 번역문. 실패 시 예외를 던져 호출 측이 스킵하고 원문으로 폴백하도록 한다.
     */
    public String translate(String text, String targetLang) {
        String languageName = LANGUAGE_NAMES.get(targetLang);
        if (languageName == null) {
            throw new IllegalArgumentException("지원하지 않는 번역 대상 언어: " + targetLang);
        }

        String result = requestTranslation(text, languageName, targetLang);
        if (isJapaneseWithoutKana(targetLang, result)) {
            log.warn("일본어 번역에 가나가 없어 다시 호출: 원문={}자", text.length());
            result = requestTranslation(text, languageName, targetLang);
            if (isJapaneseWithoutKana(targetLang, result)) {
                throw new IllegalStateException("일본어 번역에 가나가 없음(중국어 출력 의심)");
            }
        }
        return result;
    }

    /**
     * OpenAI 를 한 번 부르고, 빈 응답과 비정상적으로 긴 응답은 예외로 거른다.
     *
     * <p>text : 원문 ("강풍주의보 발효 [태안군]")
     * <p>languageName : 프롬프트용 언어 이름 ("일본어")
     * <p>targetLang : 대상 언어 코드 ("JA")
     *
     * <p>(text, languageName, targetLang) -> 앞뒤 공백을 뗀 번역문
     * <p>예 : ("강풍주의보 발효 [태안군]", "일본어", "JA") -> "強風注意報発令中 [泰安郡]"
     */
    private String requestTranslation(String text, String languageName, String targetLang) {
        String translated = chatClient.prompt()
                .options(OpenAiChatOptions.builder()
                        .model(MODEL)
                        .temperature(TEMPERATURE)
                        .reasoningEffort(REASONING_EFFORT)
                        .build())
                .user(buildPrompt(text, languageName))
                .call()
                .content();

        if (translated == null || translated.isBlank()) {
            throw new IllegalStateException("번역 결과가 비어 있음: targetLang=" + targetLang);
        }

        String result = translated.trim();
        if (isSuspiciouslyLong(text, result)) {
            throw new IllegalStateException(
                    "번역문이 원문 대비 비정상적으로 김(설명 혼입 의심): targetLang=" + targetLang
                            + ", 원문=" + text.length() + "자, 번역=" + result.length() + "자");
        }
        return result;
    }

    /**
     * 일본어 번역이 가나 없이 나왔는지.
     *
     * <p>targetLang : 대상 언어 코드 ("JA")
     * <p>translated : 번역문 ("大风注意报持续发布中……")
     *
     * <p>(targetLang, translated) -> boolean
     * <p>예 : ("JA", 가나 없는 20자 이상) -> true, ("JA", "大雨警報") -> false, ("ZH", 무엇이든) -> false
     */
    static boolean isJapaneseWithoutKana(String targetLang, String translated) {
        return "JA".equals(targetLang)
                && translated.length() >= KANA_CHECK_MIN_LENGTH
                && !KANA.matcher(translated).find();
    }

    /**
     * 번역문이 원문 대비 비정상적으로 길어 설명·주석이 섞였다고 볼 수 있는지.
     *
     * <p>외부 의존성 없는 순수 판정이라 분리해 둔다 — 언어별 팽창률 경계는 네트워크 호출 없이
     * 단위 테스트로 검증한다.
     *
     * <p>한글 1음절이 목표 언어에서 몇 글자가 되는지는 언어마다 크게 다르다. 한자·간지를 쓰는
     * ZH/JA 는 원문보다 짧아지기도 하지만, 라틴 문자 계열은 확실히 길어진다(실측: 한국어 95자
     * 재난문자 → 영어 약 235자, 2.5배). 그래서 배수를 넉넉히 잡는다 — 정상 번역을 잘못 버리면
     * 그 언어 사용자에게만 조용히 원문(한국어)이 노출돼 알아채기 어렵기 때문이다.
     *
     * <p><b>한계</b>: EN 2.5배는 실측이지만 "이상 응답은 보통 10배 이상"은 실측 근거가 없는
     * 가정이다. 실측치가 쌓이면 배수를 다시 조정할 것.
     */
    static boolean isSuspiciouslyLong(String source, String translated) {
        if (source == null || translated == null) {
            return false;
        }
        int limit = Math.max(MIN_LENGTH_ALLOWANCE, source.length() * MAX_LENGTH_RATIO);
        return translated.length() > limit;
    }

    /**
     * 지명 관련 규칙은 한 덩어리로 묶어 "한글을 남기지 않는다"까지 못박는다. 규칙이 "안의 지명만
     * 번역한다"와 "통용 표기가 없으면 음차한다"로 흩어져 있을 때, 통용 표기가 거의 없는 언어에서
     * 모델이 "옮길 표기가 없으니 원문 유지"로 해석해 대괄호 안 한글을 그대로 남기는 사례가
     * 실측됐다(당시 지원하던 TH 5건 중 1건 `[태안군]`. TH 는 2026-08-11 에 지원 언어에서 빠졌지만
     * 규칙 자체는 남긴다 — 원인이 언어가 아니라 규칙의 분산이었기 때문이다).
     * 마지막 줄은 개별 규칙이 아니라 출력 전체에 대한 불변 조건이다.
     *
     * <p><b>음차 방법을 프롬프트로 지시하지 않는다.</b> 한때 "먼저 로마자로 옮긴 뒤 그 발음을 대상
     * 언어 문자로 표기하라"는 2단계 지시를 넣었으나, 프롬프트에 {@code 태안 → Taean} 을 예시로
     * 함께 준 경우에만 통과하고 예시에서 빼면 글자 하나까지 동일하게 실패했다 — 규칙이 일반화되지
     * 않고 예시를 암기할 뿐이었다. 근거 없는 지시를 남겨두면 다른 언어의 고유 음역 관행(JA 가나
     * 음독, ZH 한자음 대응)까지 영어 발음 경유로 왜곡할 위험만 있어 걷어냈다.
     *
     * <p><b>지명 표기는 결국 프롬프트로 풀 문제가 아니다.</b> 모델은 통용 표기를 아는 지명은 맞히고
     * (谷城郡·茂朱郡·瑞山市) 모르는 지명은 한자를 날조한다(수락→修楽, 염치→廉置, 염성→廉城 — 실측).
     * 정답은 이미 {@code legal_district_translation} 시드에 있으므로, 모델에게 맡기지 말고 그
     * 표기를 주입·치환하는 방향으로 옮겨야 한다. 그 전까지 이 규칙은 차선책이다.
     *
     * <p>예시로 드는 지명({@code [경주시]})은 {@code OpenAiTranslationClientRealApiTest} 의 고정
     * 원문({@code [태안군]})과 겹치지 않게 유지한다. 겹치면 테스트가 통과해도 "규칙이 임의의 지명에
     * 일반화된다"가 아니라 "예시로 준 지명을 재현한다"만 검증하게 된다.
     *
     * <p>포맷 인자는 위치 지정자(`%1$s`=언어명, `%2$s`=원문)로 명시한다 — 일반 `%s`와 섞으면
     * 규칙을 추가·삭제할 때 인자 순서가 조용히 어긋난다.
     */
    private String buildPrompt(String text, String languageName) {
        return """
                너는 한국 재난안전문자 전문 번역기다. 아래 원문을 %1$s로 번역해라.

                규칙:
                - 번역문만 출력한다. 설명·따옴표·머리말·번역 노트를 붙이지 않는다.
                - 원문에 없는 내용을 추가하거나 추측해서 보충하지 않는다.
                - ▲ · ※ 등 기호와 줄바꿈·문장 구조를 원문 그대로 보존한다.
                - 대괄호로 감싼 발신 기관 표기(예: [경주시])는 대괄호를 유지한 채 안의 지명을 %1$s로 옮긴다.
                - 지명·기관명은 %1$s의 통용 표기를 쓰고, 통용 표기가 없으면 음차한다.
                  한글을 그대로 두거나 한 음절이라도 한글로 남겨서는 안 된다.
                - "발효/해제/특보/주의보/경보"는 기상·재난 경보 용어로 해석한다(발효 = 경보가 유효함).
                - 붙여 쓴 행정 용어(예: 산사태취약지역, 호우주의보)를 하나의 용어로 인식해 번역한다.
                - 최종 출력에 한글이 한 글자도 남아서는 안 된다.

                원문:
                %2$s
                """.formatted(languageName, text);
    }
}
