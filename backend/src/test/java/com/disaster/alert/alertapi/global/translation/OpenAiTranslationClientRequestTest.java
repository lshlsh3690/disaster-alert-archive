package com.disaster.alert.alertapi.global.translation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Spring AI 가 실제로 내보내는 요청 본문과 JA 재호출을 가짜 HTTP 서버로 검증한다(OpenAI 호출 없음). */
@DisplayName("OpenAiTranslationClient 요청")
class OpenAiTranslationClientRequestTest {

    private static final String SOURCE = "우리 군에 강풍주의보 지속 중입니다. 외출을 자제하시기 바랍니다. [태안군]";
    private static final String KANA = "当郡に強風注意報が継続中です。外出をお控えください。[泰安郡]";
    private static final String CHINESE = "我郡大风注意报持续发布中，请尽量避免外出，注意安全。[泰安郡]";

    private final RestClient.Builder restClient = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(restClient).build();
    private final OpenAiTranslationClient client = new OpenAiTranslationClient(ChatClient.builder(
            OpenAiChatModel.builder()
                    .openAiApi(OpenAiApi.builder().apiKey("test-key").restClientBuilder(restClient).build())
                    // application.yml 의 공용 기본값과 같게 둔다. 번역이 이 값을 덮어쓰는지 본다
                    .defaultOptions(OpenAiChatOptions.builder().model("gpt-4o-mini").temperature(0.0).build())
                    .build()));

    private void respond(String... contents) {
        for (String content : contents) {
            server.expect(ExpectedCount.once(), requestTo("https://api.openai.com/v1/chat/completions"))
                    .andRespond(withSuccess("""
                            {"id":"x","object":"chat.completion","created":0,"model":"gpt-6-luna",
                             "choices":[{"index":0,"finish_reason":"stop",
                                         "message":{"role":"assistant","content":"%s"}}]}
                            """.formatted(content), MediaType.APPLICATION_JSON));
        }
    }

    @Test
    @DisplayName("gpt-6-luna, reasoning_effort none, temperature 0 이 요청에 실린다")
    void sendsModelReasoningEffortAndTemperature() {
        server.expect(jsonPath("$.model").value("gpt-6-luna"))
                .andExpect(jsonPath("$.reasoning_effort").value("none"))
                .andExpect(jsonPath("$.temperature").value(0.0))
                .andExpect(jsonPath("$.max_tokens").doesNotExist())
                .andRespond(withSuccess("""
                        {"choices":[{"index":0,"message":{"role":"assistant","content":"Strong wind"}}]}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.translate("강풍", "EN")).isEqualTo("Strong wind");
        server.verify();
    }

    @Test
    @DisplayName("JA 가 가나 없이 오면 한 번 다시 부르고 그 결과를 쓴다")
    void retriesJapaneseWithoutKana() {
        respond(CHINESE, KANA);

        assertThat(client.translate(SOURCE, "JA")).isEqualTo(KANA);
        server.verify();
    }

    @Test
    @DisplayName("다시 불러도 가나가 없으면 예외 (호출 2번)")
    void throwsWhenSecondJapaneseAlsoHasNoKana() {
        respond(CHINESE, CHINESE);

        assertThatThrownBy(() -> client.translate(SOURCE, "JA")).isInstanceOf(IllegalStateException.class);
        server.verify();
    }

    @Test
    @DisplayName("20자 미만의 한자만인 JA 와, 가나 없는 ZH 는 다시 부르지 않는다")
    void doesNotCheckShortJapaneseOrChinese() {
        respond("大雨警報", CHINESE);

        // 유형명처럼 짧은 결과는 한자만으로 정상
        assertThat(client.translate("호우경보", "JA")).isEqualTo("大雨警報");
        assertThat(client.translate(SOURCE, "ZH")).isEqualTo(CHINESE);
        server.verify();
    }

    @Test
    @DisplayName("길이 경계 — 19자는 검사하지 않고 20자부터 검사한다")
    void kanaCheckStartsAtTwentyCharacters() {
        assertThat(OpenAiTranslationClient.isJapaneseWithoutKana("JA", "雨".repeat(19))).isFalse();
        assertThat(OpenAiTranslationClient.isJapaneseWithoutKana("JA", "雨".repeat(20))).isTrue();
        // 가타카나 한 글자만 있어도 일본어로 본다. 가운뎃점(・)은 가나가 아니다
        assertThat(OpenAiTranslationClient.isJapaneseWithoutKana("JA", "雨".repeat(20) + "ダ")).isFalse();
        assertThat(OpenAiTranslationClient.isJapaneseWithoutKana("JA", "雨".repeat(20) + "・")).isTrue();
    }
}
