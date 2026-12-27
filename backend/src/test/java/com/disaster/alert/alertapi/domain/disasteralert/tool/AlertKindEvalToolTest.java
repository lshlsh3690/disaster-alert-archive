package com.disaster.alert.alertapi.domain.disasteralert.tool;

import com.disaster.alert.alertapi.domain.disasteralert.model.AlertKind;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.domain.disasteralert.service.AlertKindClassifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.openai.OpenAiChatOptions;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AlertKindEvalToolTest {

    private static DisasterAlert alert(long id, String message) {
        return DisasterAlert.builder().id(id).disasterType("산불").message(message).build();
    }

    private static AlertKindClassifier classifier() {
        AlertKindClassifier classifier = mock(AlertKindClassifier.class);
        when(classifier.options()).thenReturn(OpenAiChatOptions.builder()
                .model("gpt-6-luna").temperature(0.0).reasoningEffort("none").maxCompletionTokens(100).build());
        when(classifier.promptHash()).thenReturn("p1");
        return classifier;
    }

    @Test
    @DisplayName("문자별 정답·답과 틀린 건수, 호출 실패, 토큰을 결과로 만든다")
    void buildsReport() {
        AlertKindClassifier classifier = classifier();
        when(classifier.ask(anyString(), anyString())).thenAnswer(call -> switch ((String) call.getArgument(1)) {
            case "맞음" -> new AlertKindClassifier.Answer("INCIDENT", 100, 2);
            case "틀림" -> new AlertKindClassifier.Answer("INCIDENT", 110, 2);
            case "못읽음" -> new AlertKindClassifier.Answer("글쎄요", 120, 4);
            default -> throw new RuntimeException("HTTP 500");
        });
        Map<Long, AlertKind> human = new LinkedHashMap<>();
        human.put(1L, AlertKind.INCIDENT);
        human.put(2L, AlertKind.ADVISORY);
        human.put(3L, AlertKind.ADVISORY);
        human.put(4L, AlertKind.INCIDENT);
        human.put(5L, AlertKind.INCIDENT);   // DB 에 없음
        Map<Long, DisasterAlert> alerts = Map.of(1L, alert(1, "맞음"), 2L, alert(2, "틀림"),
                3L, alert(3, "못읽음"), 4L, alert(4, "실패"));

        AlertKindEvalReport report = AlertKindEvalTool.evaluate(classifier, human, alerts);

        assertThat(report.model()).isEqualTo("gpt-6-luna");
        assertThat(report.options()).isEqualTo(new AlertKindEvalReport.Options(0.0, "none", 100));
        assertThat(report.promptHash()).isEqualTo("p1");
        // (맞음, 틀림, 못읽음, 호출 실패) -> 틀림 1(안내->사건), 미분류 1, 호출 실패 1
        assertThat(report.total()).isEqualTo(4);
        assertThat(report.wrong()).isEqualTo(1);
        assertThat(report.advisoryAsIncident()).isEqualTo(1);
        assertThat(report.incidentAsAdvisory()).isZero();
        assertThat(report.unclassified()).isEqualTo(1);
        assertThat(report.callFailures()).isEqualTo(1);
        assertThat(report.inputTokens()).isEqualTo(330);
        assertThat(report.outputTokens()).isEqualTo(8);
        assertThat(report.notInDb()).containsExactly(5L);
        assertThat(report.rows().get(2))
                .isEqualTo(new AlertKindEvalReport.Row(3, "산불", AlertKind.ADVISORY, "글쎄요", null, false));
        assertThat(report.rows().get(3))
                .isEqualTo(new AlertKindEvalReport.Row(4, "산불", AlertKind.INCIDENT, null, null, true));
    }

    @Test
    @DisplayName("평가 셋 해시는 순서와 무관하고 본문이나 정답이 바뀌면 달라진다")
    void evalSetHashFollowsContent() {
        AlertKindEvalReport.Case a = new AlertKindEvalReport.Case(1, "산불", "본문", AlertKind.INCIDENT);
        AlertKindEvalReport.Case b = new AlertKindEvalReport.Case(2, null, "본문2", AlertKind.ADVISORY);
        String hash = AlertKindEvalReport.evalSetHash(List.of(a, b));

        assertThat(AlertKindEvalReport.evalSetHash(List.of(b, a))).isEqualTo(hash);
        assertThat(AlertKindEvalReport.evalSetHash(List.of(a,
                new AlertKindEvalReport.Case(2, null, "본문3", AlertKind.ADVISORY)))).isNotEqualTo(hash);
        assertThat(AlertKindEvalReport.evalSetHash(List.of(a,
                new AlertKindEvalReport.Case(2, null, "본문2", AlertKind.INCIDENT)))).isNotEqualTo(hash);
    }

    private static AlertKindEvalReport report(String model, String promptHash, String setHash, AlertKind predicted) {
        return AlertKindEvalReport.of(model, new AlertKindEvalReport.Options(0.0, null, 100), promptHash, setHash,
                List.of(), List.of(new AlertKindEvalReport.Row(7, "산불", AlertKind.ADVISORY,
                        predicted.name(), predicted, false)), 10, 1);
    }

    @Test
    @DisplayName("저장한 결과 파일 둘을 읽어 답이 갈린 문자를 보여 준다")
    void comparesSavedFiles(@TempDir Path dir) {
        Path a = dir.resolve("a/mini.json");
        Path b = dir.resolve("b/luna.json");
        AlertKindEvalTool.write(a, report("gpt-4o-mini", "p", "s", AlertKind.ADVISORY));
        AlertKindEvalTool.write(b, report("gpt-6-luna", "p", "s", AlertKind.INCIDENT));

        String text = AlertKindEvalReport.compare(AlertKindEvalTool.read(a), AlertKindEvalTool.read(b));

        // 7번 : 정답 비사건, mini 비사건, luna 사건
        assertThat(text).contains("gpt-4o-mini", "gpt-6-luna", "7 [산불] 정답=ADVISORY ADVISORY -> INCIDENT");
    }

    @Test
    @DisplayName("이미 있는 결과 경로는 호출 전에 거절한다")
    void refusesExistingOutput(@TempDir Path dir) {
        AlertKindEvalTool.write(dir.resolve("a.json"), report("m", "p", "s", AlertKind.ADVISORY));

        // 이미 있는 파일, 폴더 -> 예외
        assertThatThrownBy(() -> AlertKindEvalTool.requireNewFile(dir.resolve("a.json"))).hasMessageContaining("이미 있습니다");
        assertThatThrownBy(() -> AlertKindEvalTool.requireNewFile(dir)).hasMessageContaining("이미 있습니다");
        // 없는 경로 -> 통과
        AlertKindEvalTool.requireNewFile(dir.resolve("b/c.json"));
        assertThat(dir.resolve("b")).isDirectory();
    }

    @Test
    @DisplayName("프롬프트 해시나 평가 셋 해시가 다르면 비교하지 않는다")
    void refusesDifferentHashes() {
        AlertKindEvalReport base = report("m", "p", "s", AlertKind.ADVISORY);

        assertThatThrownBy(() -> AlertKindEvalReport.compare(base, report("m", "다름", "s", AlertKind.ADVISORY)))
                .hasMessageContaining("프롬프트 해시");
        assertThatThrownBy(() -> AlertKindEvalReport.compare(base, report("m", "p", "다름", AlertKind.ADVISORY)))
                .hasMessageContaining("평가 셋 해시");
    }
}
