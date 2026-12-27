package com.disaster.alert.alertapi.domain.news.service;

import com.disaster.alert.alertapi.domain.news.model.NewsKeywordSanitizer;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.ResponseFormat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * "기타" 유형 사건의 기사 검색 핵심어를 문자 본문에서 LLM 으로 뽑는다(FR-004a, research R6).
 *
 * <p>낙석·축제·에어쇼처럼 미리 단어 표를 만들 수 없는 사건이 대부분이라 사전 대신 LLM 을 쓴다.
 * 사건당 평생 한 번 부르고(결과는 검색 기록에 저장), 결과는 {@link NewsKeywordSanitizer} 가 한 번 더 거른다 —
 * 프롬프트가 이름·지역명을 빼라고 해도 모델이 지키지 않을 수 있어서다(FR-011).
 *
 * <p>빈은 {@code NewsKeywordClientConfig} 가 요청 시간 제한이 있는 전용 {@link ChatModel} 을 넣어 만든다.
 */
@RequiredArgsConstructor
@Slf4j
public class NewsKeywordExtractor {

    private static final String MODEL = "gpt-6-luna";
    // 같은 사건은 같은 핵심어가 나와야 실측(kw.js)과 운영 결과를 비교할 수 있어 온도 0
    private static final double TEMPERATURE = 0.0;
    // 답은 단어 두 개짜리 JSON 이다 — 설명을 덧붙이려 해도 잘리게 막는다(잘리면 JSON 이 깨져 실패로 센다)
    private static final int MAX_TOKENS = 60;
    // 같은 사건의 문자는 내용이 겹친다 — 3건이면 사건을 가리키는 단어가 나오고 입력 토큰은 작게 유지된다
    private static final int MAX_BODIES = 3;

    /** 실측(kw.js, 기타 사건 30건 중 23건 적절)과 같은 규칙. 바꾸면 기타 사건 표본으로 다시 잰다. */
    private static final String INSTRUCTIONS = """
            너는 한국 재난문자로 뉴스 기사를 검색할 때 쓸 핵심어를 고른다.
            아래 재난문자들은 모두 같은 사건에 대해 발송된 것이다.

            [규칙]
            - 이 사건을 다른 사건과 구별해 주는 구체적인 명사를 1~2개 고른다. 예: 늑대, 낙석, 퀴어문화축제, 에어쇼
            - 지역명(시도·시군구·읍면동·도로명)은 넣지 않는다. 지역은 따로 검색한다.
            - 기관명(○○시청, ○○경찰서, 소방서 등)은 넣지 않는다.
            - 어느 사건에나 쓰이는 일반어(안전, 주의, 안내, 통제, 협조, 우회, 발생, 사고, 피해, 대피 등)는 넣지 않는다.
            - 사람 이름, 나이, 전화번호, 차량번호 같은 개인 정보는 절대 넣지 않는다.
            - 마땅한 단어가 없으면 빈 배열을 돌려준다.

            [답변 형식]
            JSON 객체 하나만 답한다. 설명을 덧붙이지 않는다.
            {"keywords": ["핵심어1", "핵심어2"]}

            [재난문자]
            """;

    private final ChatModel chatModel;
    private final ObjectMapper objectMapper;

    /**
     * @param bodies        사건 문자 본문(서로 다른 본문 앞 {@value #MAX_BODIES}건만 쓴다)
     * @param regionAliases 사건 대표 지역의 별칭 — 핵심어에서 뺀다
     * @return 정리된 핵심어(최대 2개). 빈 목록이면 "핵심어 없음"(NONE), 빈 Optional 이면 추출 실패(FAILED)
     */
    public Optional<List<String>> extract(List<String> bodies, List<String> regionAliases) {
        try {
            OpenAiChatOptions options = OpenAiChatOptions.builder()
                    .model(MODEL)
                    .temperature(TEMPERATURE)
                    // 새 모델은 max_tokens 대신 max_completion_tokens 를 받고, 추론을 끄지 않으면 출력 한도를 추론에 쓴다
                    .reasoningEffort("none")
                    .maxCompletionTokens(MAX_TOKENS)
                    .responseFormat(ResponseFormat.builder().type(ResponseFormat.Type.JSON_OBJECT).build())
                    .build();
            ChatResponse response = chatModel.call(new Prompt(buildPrompt(bodies), options));
            String raw = response.getResult().getOutput().getText();
            return Optional.of(NewsKeywordSanitizer.sanitize(parseKeywords(raw), regionAliases, bodies));
        } catch (Exception e) {
            // 정상 흐름에서도 생기는 외부 실패라 warn — 6시간 뒤 다시 시도한다(R3). 본문은 개인 정보가 있어 남기지 않는다
            log.warn("뉴스 핵심어 추출 실패: {}", e.toString());
            return Optional.empty();
        }
    }

    private static String buildPrompt(List<String> bodies) {
        StringBuilder sb = new StringBuilder(INSTRUCTIONS);
        bodies.stream().distinct().limit(MAX_BODIES).forEach(body ->
                sb.append("- ").append(body.replaceAll("\\s+", " ").trim()).append('\n'));
        return sb.toString();
    }

    /**
     * {@code {"keywords": [...]}} 의 문자열 원소. 배열이 아니라 문자열 하나만 온 경우도 받아 준다 —
     * temperature 0 이라 같은 사건은 같은 응답이 나오므로, 특정 사건에서 모델이 매번 배열이 아닌
     * 형식으로만 답하면 6시간마다 유료 호출이 영원히 실패로 반복된다(code-reviewer 지적). 그 밖의
     * 형식(숫자·객체, 배열 안의 문자열 아닌 원소)은 그대로 예외를 던져 실패로 센다.
     */
    private List<String> parseKeywords(String raw) throws Exception {
        JsonNode keywords = objectMapper.readTree(raw).path("keywords");
        if (keywords.isTextual()) {
            return List.of(keywords.asText());
        }
        if (!keywords.isArray()) {
            throw new IllegalStateException("keywords 배열이 없는 응답");
        }
        List<String> result = new ArrayList<>();
        for (JsonNode node : keywords) {
            if (!node.isTextual()) {
                throw new IllegalStateException("문자열이 아닌 keywords 원소");
            }
            result.add(node.asText());
        }
        return result;
    }
}
