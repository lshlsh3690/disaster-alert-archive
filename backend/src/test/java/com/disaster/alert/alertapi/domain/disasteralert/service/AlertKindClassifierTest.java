package com.disaster.alert.alertapi.domain.disasteralert.service;

import com.disaster.alert.alertapi.domain.disasteralert.model.AlertKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AlertKindClassifierTest {

    // 결정: LLM 호출이 터져도 예외를 밖으로 내보내지 않고 empty 를 돌려준다(분류 실패가 수집을 막으면 안 됨).
    // 주의: 구현이 부르는 건 call(Prompt) 라서 스텁도 그걸 걸어야 한다. call(String) 에 걸면 NPE 가 catch 에
    // 잡혀 예외 처리와 무관하게 통과한다. verify 로 실제 호출 경로까지 확인한다.
    @Test
    @DisplayName("ChatModel 호출이 예외를 던지면 예외 없이 Optional.empty 를 돌려준다")
    void returnsEmptyWhenChatModelThrows() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenThrow(new RuntimeException("LLM down"));

        assertThat(new AlertKindClassifier(chatModel, "gpt-6-luna", "none").classify("산불", "OO읍 산24 산불 발생")).isEmpty();
        verify(chatModel).call(any(Prompt.class));
    }

    @Test
    @DisplayName("분류 요청은 gpt-6-luna 를 추론 없이 부른다")
    void requestsLunaWithoutReasoning() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("INCIDENT")))));
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);

        // "INCIDENT" 응답 -> AlertKind.INCIDENT
        assertThat(new AlertKindClassifier(chatModel, "gpt-6-luna", "none").classify("산불", "OO읍 산24 산불 발생")).contains(AlertKind.INCIDENT);

        verify(chatModel).call(prompt.capture());
        OpenAiChatOptions options = (OpenAiChatOptions) prompt.getValue().getOptions();
        assertThat(options.getModel()).isEqualTo("gpt-6-luna");
        assertThat(options.getTemperature()).isZero();
        assertThat(options.getReasoningEffort()).isEqualTo("none");
        assertThat(options.getMaxCompletionTokens()).isEqualTo(100);
        assertThat(options.getMaxTokens()).isNull(); // 새 모델은 max_tokens 를 거절한다
    }

    @Test
    @DisplayName("설정으로 바꾼 모델을 부르고, 추론 설정이 비면 reasoning_effort 를 보내지 않는다")
    void usesConfiguredModelAndOmitsBlankReasoningEffort() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("ADVISORY")))));
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);

        // 설정 (gpt-4o-mini, "") -> 요청 모델 gpt-4o-mini, reasoning_effort 없음
        AlertKindClassifier classifier = new AlertKindClassifier(chatModel, "gpt-4o-mini", "");
        classifier.classify("안개", "짙은 안개 주의");

        verify(chatModel).call(prompt.capture());
        OpenAiChatOptions options = (OpenAiChatOptions) prompt.getValue().getOptions();
        assertThat(options.getModel()).isEqualTo("gpt-4o-mini");
        assertThat(options.getReasoningEffort()).isNull();
        assertThat(classifier.options().getModel()).isEqualTo("gpt-4o-mini");
    }

    @Test
    @DisplayName("ask 는 답 원문과 토큰을 돌려주고 호출 실패는 숨기지 않는다")
    void askReturnsAnswerAndTokens() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("INCIDENT"))),
                        ChatResponseMetadata.builder().usage(new DefaultUsage(1200, 3)).build()))
                .thenThrow(new RuntimeException("LLM down"));
        AlertKindClassifier classifier = new AlertKindClassifier(chatModel, "gpt-6-luna", "none");

        // 응답 -> (INCIDENT, 입력 1200, 출력 3)
        assertThat(classifier.ask("산불", "산불 발생"))
                .isEqualTo(new AlertKindClassifier.Answer("INCIDENT", 1200, 3));
        // 호출 예외 -> 그대로 던진다(평가 도구가 호출 실패로 센다)
        assertThatThrownBy(() -> classifier.ask("산불", "산불 발생")).hasMessage("LLM down");
        // 프롬프트 리소스의 해시 -> SHA-256 16진수 64자
        assertThat(classifier.promptHash()).matches("[0-9a-f]{64}");
    }

    @Test
    @DisplayName("설정 alert-kind.model 이 빈의 모델이 되고, 설정이 없으면 gpt-6-luna 다")
    void modelComesFromProperty() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withBean(ChatModel.class, () -> mock(ChatModel.class))
                .withBean(AlertKindClassifier.class);

        // 설정 없음 -> (gpt-6-luna, none)
        runner.run(context -> {
            OpenAiChatOptions options = context.getBean(AlertKindClassifier.class).options();
            assertThat(options.getModel()).isEqualTo("gpt-6-luna");
            assertThat(options.getReasoningEffort()).isEqualTo("none");
        });
        // (gpt-4o-mini, 빈 값) -> (gpt-4o-mini, 안 보냄)
        runner.withPropertyValues("alert-kind.model=gpt-4o-mini", "alert-kind.reasoning-effort=").run(context -> {
            OpenAiChatOptions options = context.getBean(AlertKindClassifier.class).options();
            assertThat(options.getModel()).isEqualTo("gpt-4o-mini");
            assertThat(options.getReasoningEffort()).isNull();
        });
    }
}
