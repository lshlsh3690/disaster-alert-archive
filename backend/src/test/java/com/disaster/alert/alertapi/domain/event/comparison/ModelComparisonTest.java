package com.disaster.alert.alertapi.domain.event.comparison;

import com.disaster.alert.alertapi.domain.event.comparison.CandidateModels.Model;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ModelComparisonTest {

    private static final Path LABELS = Path.of("evaluation/datasets/cluster-eval-2026-11.json");
    private static final Path SNAPSHOT = Path.of("evaluation/datasets/model-comparison-input.json");

    @Test
    @DisplayName("판사 문제는 SAME 144·DIFF 81, 폴백은 운영 거리 구간의 쌍만 탈락 판단에 쓴다")
    void casesFromSnapshot() throws IOException {
        ComparisonInputs inputs = new ComparisonInputs(LABELS, SNAPSHOT);

        List<Case> judge = inputs.cases(Role.JUDGE);
        assertThat(judge).filteredOn(c -> c.label() == Answer.SAME).hasSize(144);
        assertThat(judge).filteredOn(c -> c.label() == Answer.DIFF).hasSize(81);
        assertThat(judge.get(0).prompt()).contains("[문자 1]", "[사실 - 규칙으로 계산한 값", "[답변 형식]");

        List<Case> fallback = inputs.cases(Role.FALLBACK);
        assertThat(fallback).filteredOn(c -> c.decisive() && c.label() == Answer.SAME).hasSize(34);
        assertThat(fallback).filteredOn(c -> c.decisive() && c.label() == Answer.DIFF).hasSize(10);
        assertThat(fallback.get(0).prompt()).contains("[대상 문자]", "1) ", "NONE");
    }

    @Test
    @DisplayName("폴백 응답은 운영 파서로 읽고, 번호도 NONE 도 아니면 형식 실패다")
    void parsesFallbackAnswer() {
        assertThat(ComparisonInputs.parseFallback("1")).isEqualTo(Answer.SAME);
        assertThat(ComparisonInputs.parseFallback("NONE")).isEqualTo(Answer.DIFF);
        assertThat(ComparisonInputs.parseFallback("2")).isEqualTo(Answer.FORMAT_FAILURE);
        assertThat(ComparisonInputs.parseFallback("같은 사건")).isEqualTo(Answer.FORMAT_FAILURE);
    }

    @Test
    @DisplayName("UNSURE·형식 실패는 틀린 것으로 세고, 순손실 문턱과 형식 실패 3개에서 탈락한다")
    void scoresAgainstBaseline() {
        List<Case> cases = new ArrayList<>();
        Map<String, Answer> answers = new java.util.HashMap<>();
        Map<String, Boolean> base = new java.util.HashMap<>();
        for (int i = 0; i < 6; i++) {
            cases.add(new Case("s" + i, Answer.SAME, true, ""));
            answers.put("s" + i, i < 4 ? Answer.UNSURE : Answer.SAME);
            base.put("s" + i, true);
        }
        cases.add(new Case("d0", Answer.DIFF, true, ""));
        answers.put("d0", Answer.DIFF);
        base.put("d0", false);

        Scorer.RunScore four = Scorer.score(cases, answers, base);
        assertThat(four.netLossSame()).isEqualTo(4);
        assertThat(four.netLossDiff()).isEqualTo(-1);
        assertThat(four.sameCorrect()).isEqualTo(2);
        assertThat(four.eliminated()).isFalse();

        answers.put("s4", Answer.DIFF);
        assertThat(Scorer.score(cases, answers, base).eliminated()).isTrue();

        answers.put("s4", Answer.SAME);
        for (int i = 0; i < 3; i++) {
            answers.put("s" + i, Answer.FORMAT_FAILURE);
        }
        assertThat(Scorer.score(cases, answers, base).eliminated()).isTrue();
        assertThat(Scorer.majorityCorrect(Answer.SAME, List.of(Answer.SAME, Answer.DIFF, Answer.SAME))).isTrue();
    }

    @Test
    @DisplayName("생각을 끄는 요청 모양: OpenAI 새 모델은 reasoning_effort none, 기준선은 운영과 같은 max_tokens")
    void requestShapes() {
        var luna = new OpenAiCompatibleCaller(CandidateModels.of("gpt-6-luna"), "http://localhost", "k").body("p", 5);
        assertThat(luna.get("reasoning_effort").asText()).isEqualTo("none");
        assertThat(luna.get("max_completion_tokens").asInt()).isEqualTo(5);

        var baseline = new OpenAiCompatibleCaller(CandidateModels.GPT_4O, "http://localhost", "k").body("p", 5);
        assertThat(baseline.get("max_tokens").asInt()).isEqualTo(5);
        assertThat(baseline.has("reasoning_effort")).isFalse();
    }

    @Test
    @DisplayName("가짜 서버로 끝까지: 온도 거부는 한 번 빼고 다시, 429 는 재시도, 저장한 쌍은 다시 부르지 않는다")
    void endToEndAgainstStubServer(@TempDir Path out) throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            int n = requests.incrementAndGet();
            int status = 200;
            String response = "{\"choices\":[{\"message\":{\"content\":\"SAME\"}}],\"usage\":{\"prompt_tokens\":10,\"completion_tokens\":1}}";
            if (n == 1) {
                status = 429;
                response = "{}";
            } else if (body.contains("reasoning_effort") && body.contains("temperature")) {
                status = 400;
                response = "{\"error\":\"temperature is not supported\"}";
            }
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            ModelComparisonRunner runner = new ModelComparisonRunner(LABELS, SNAPSHOT, out);
            List<Model> models = List.of(CandidateModels.GPT_4O, CandidateModels.of("gpt-6-luna"));
            var callers = (java.util.function.Function<Model, ModelCaller>)
                    m -> new OpenAiCompatibleCaller(m, url, "k", 1);

            runner.run(List.of(Role.JUDGE), r -> models, 1, callers, 100);
            int afterFirst = requests.get();
            runner.run(List.of(Role.JUDGE), r -> models, 1, callers, 100);

            assertThat(afterFirst).isEqualTo(225 * 2 + 2);
            assertThat(requests.get()).isEqualTo(afterFirst);
            assertThat(runner.report(List.of(Role.JUDGE)))
                    .contains("| gpt-6-luna | 1 | 144/144 | 0/81 |", "탈락");
            assertThat(runner.report(List.of(Role.JUDGE))).doesNotContain("| 통과 |");
            assertThatThrownBy(() -> ModelComparisonRunner.main(new String[]{"run", "--model=gpt-6-luna", "--confirm-paid"}))
                    .hasMessageContaining("모르는 옵션");
            assertThatThrownBy(() -> runner.run(List.of(Role.FALLBACK), r -> models, 1, callers, 0))
                    .hasMessageContaining("비용 상한");
        } finally {
            server.stop(0);
        }
    }
}
