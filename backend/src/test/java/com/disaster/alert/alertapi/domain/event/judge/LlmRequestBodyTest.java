package com.disaster.alert.alertapi.domain.event.judge;

import com.disaster.alert.alertapi.domain.event.evaluation.AlertPlaceFacts.AgencyKind;
import com.disaster.alert.alertapi.domain.event.evaluation.AlertPlaceFacts.AlertFacts;
import com.disaster.alert.alertapi.domain.event.evaluation.AlertPlaceFacts.PairFacts;
import com.disaster.alert.alertapi.domain.event.evaluation.AlertPlaceFacts.SigunguRelation;
import com.disaster.alert.alertapi.domain.event.judge.ClusteringJudge.JudgeAlert;
import com.disaster.alert.alertapi.domain.event.judge.ClusteringJudge.JudgeInput;
import com.disaster.alert.alertapi.domain.event.service.EventLLMDecisionService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 폴백과 판사가 OpenAI 로 보내는 요청 본문. 가짜 HTTP 서버가 받으므로 유료 호출이 없다.
 * 모델 비교({@code specs/judge-candidate-selection})에서 잰 요청 값과 같아야 그 결과가 운영에도 맞는다.
 */
class LlmRequestBodyTest {

    private final List<JsonNode> requests = new ArrayList<>();
    private HttpServer server;
    private OpenAiChatModel chatModel;
    private String answer;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            requests.add(new ObjectMapper().readTree(exchange.getRequestBody()));
            byte[] body = """
                    {"id":"x","object":"chat.completion","created":0,"model":"x",
                     "choices":[{"index":0,"message":{"role":"assistant","content":"%s"},"finish_reason":"stop"}],
                     "usage":{"prompt_tokens":10,"completion_tokens":1,"total_tokens":11}}
                    """.formatted(answer).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        // 기본 옵션은 application.yml 의 spring.ai.openai.chat.options 와 같다
        chatModel = OpenAiChatModel.builder()
                .openAiApi(OpenAiApi.builder()
                        .baseUrl("http://127.0.0.1:" + server.getAddress().getPort()).apiKey("test").build())
                .defaultOptions(OpenAiChatOptions.builder().model("gpt-4o-mini").temperature(0.0).build())
                .build();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void 폴백은_gpt_6_luna_를_추론_없이_최대_100토큰으로_부른다() {
        answer = "1";

        Integer picked = new EventLLMDecisionService(chatModel).pickSameGeneralIncident("대상 문자",
                List.of(new EventLLMDecisionService.Candidate(1L, "후보 문자")));

        assertThat(picked).isZero();
        assertRequest("gpt-6-luna", 100);
    }

    @Test
    void 판사는_gpt_5_6_luna_를_추론_없이_최대_5토큰으로_부른다() {
        answer = "DIFF";
        JudgeAlert alert = new JudgeAlert(LocalDateTime.of(2026, 1, 1, 9, 0), "화재", List.of("충청북도 청주시"),
                "[청주시청] 화재 발생", new AlertFacts(Optional.of("청주시청"), AgencyKind.SIGUNGU, Optional.of("43110"), 1));

        ClusteringJudge.JudgeResult result = new ClusteringJudge(ChatClient.builder(chatModel)).judge(
                new JudgeInput(alert, alert, new PairFacts(SigunguRelation.SAME, Duration.ZERO, List.of())));

        assertThat(result.verdict()).isEqualTo(JudgeVerdict.DIFF);
        assertRequest("gpt-5.6-luna", 5);
    }

    private void assertRequest(String model, int maxCompletionTokens) {
        assertThat(requests).hasSize(1);
        JsonNode request = requests.get(0);
        assertThat(request.path("model").asText()).isEqualTo(model);
        assertThat(request.path("reasoning_effort").asText()).isEqualTo("none");
        assertThat(request.path("max_completion_tokens").asInt()).isEqualTo(maxCompletionTokens);
        assertThat(request.path("temperature").asDouble(-1)).isZero();
        // 새 모델은 max_tokens 를 받지 않는다
        assertThat(request.has("max_tokens")).isFalse();
    }
}
