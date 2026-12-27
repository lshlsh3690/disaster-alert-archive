package com.disaster.alert.alertapi.domain.disasteralert.service;

import com.disaster.alert.alertapi.domain.disasteralert.model.AlertKind;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * 재난문자를 LLM 으로 사건/비사건 분류한다. 수집 루프가 새 알림마다 동기로 부르며,
 * 실패는 예외 대신 empty(=미분류)로 돌려줘 수집·클러스터링을 막지 않는다.
 * 공유 ChatModel 을 쓰되 모델은 호출마다 설정 {@code alert-kind.model}(기본 {@link #DEFAULT_MODEL}) 로 지정하고, 프롬프트·예시는 alert-kind/ 리소스에서 기동 시 1회 읽는다.
 * <p>예: "양평사거리 화재 발생, 진화 중" → INCIDENT, "산불 발생 위험이 높으니 주의" → ADVISORY
 */
@Slf4j
@Service
public class AlertKindClassifier {

    /**
     * 설정(alert-kind.model)이 없을 때의 분류 모델. 앱 기본 모델과 따로 지정한다.
     * <p>예 : 앱 기본 모델이 gpt-4o-mini -> 이 서비스의 요청은 gpt-6-luna
     */
    public static final String DEFAULT_MODEL = "gpt-6-luna";

    /**
     * 모델 호출 한 번의 답 원문과 쓴 토큰.
     *
     * <p>text : 모델이 돌려준 글자 ("INCIDENT")
     * <p>inputTokens : 입력 토큰 수 (1200)
     * <p>outputTokens : 출력 토큰 수 (3)
     */
    public record Answer(String text, int inputTokens, int outputTokens) {
    }

    /**
     * 직접 만들지 않고 spring-ai-starter-model-openai 가 application.yml 의 spring.ai.openai 로 만든 빈을 주입받는다.
     * <p>예: api-key=${OPENAI_API_KEY}, base-url=https://api.openai.com. 모델과 온도는 {@code options} 가 덮어쓴다.
     * (spring.ai.openai.embedding 아래 값은 임베딩용이라 이 모델과 무관하다)
     */
    private final ChatModel chatModel;
    /** 시스템 프롬프트 + few-shot 쌍. 로드 실패 시 null 이고 classify 는 항상 empty 다. */
    private final List<Message> basePrompt;
    private final OpenAiChatOptions options;

    /**
     * 채팅 모델을 주입받고 기동할 때 프롬프트 리소스를 한 번 읽어 둔다. 리소스가 깨져도 앱 기동은 막지 않는다.
     * <p>예: alert-kind/ 리소스가 정상이면 → basePrompt 에 시스템 프롬프트 + 예시 쌍이 담긴다, 읽기에 실패하면 → null
     * <p>model : 분류 모델 (설정 alert-kind.model)
     * <p>reasoningEffort : 추론 강도 (설정 alert-kind.reasoning-effort). 비우면 보내지 않는다 - gpt-4o-mini 는 이 값을 받지 않는다
     */
    public AlertKindClassifier(ChatModel chatModel,
                               @Value("${alert-kind.model:" + DEFAULT_MODEL + "}") String model,
                               @Value("${alert-kind.reasoning-effort:none}") String reasoningEffort) {
        this.chatModel = chatModel;
        // 새 모델은 max_tokens 대신 max_completion_tokens 를 받고, 추론을 끄지 않으면 출력 한도를 추론에 쓴다.
        this.options = OpenAiChatOptions.builder()
                .model(model).temperature(0.0)
                .reasoningEffort(reasoningEffort.isBlank() ? null : reasoningEffort)
                .maxCompletionTokens(100).build();
        List<Message> loaded = null;                                            // 실패하면 null 로 남긴다
        try {
            loaded = loadBasePrompt();                                          // 시스템 프롬프트와 예시를 읽는다
        } catch (Exception e) {
            // 리소스가 깨졌다고 앱 기동을 막지 않는다 — 분류만 포기하고 수집은 계속한다.
            log.warn("알림 분류 프롬프트 리소스 로드 실패, 분류를 건너뜁니다: {}", e.toString());
        }
        this.basePrompt = loaded;
    }

    /**
     * 재난문자 한 건을 LLM 에 보내 사건/비사건으로 분류한다. 호출은 분류당 1회, 비용이 든다.
     * <p>예: classify("화재", "양평사거리 화재 발생 …") → Optional[INCIDENT], 본문이 비었거나 LLM 이 실패하면 → Optional.empty
     *
     * @return 분류 결과. 본문이 비었거나 LLM 실패·해석 불가면 empty(호출자는 미분류로 둔다).
     */
    public Optional<AlertKind> classify(String disasterType, String message) {
        // 1) 본문이 없거나 프롬프트가 없으면 호출하지 않는다(비용)
        if (message == null || message.isBlank() || basePrompt == null) {
            return Optional.empty();
        }
        try {
            String answer = ask(disasterType, message).text();                  // 2) 모델에 묻는다
            // 3) 정확히 읽히지 않는 답은 추측하지 않는다(null → empty)
            return Optional.ofNullable(AlertKind.fromModelAnswer(answer));      // "INCIDENT" 같은 한 단어만 인정한다
        } catch (Exception e) {
            // 정상 흐름의 분류 실패는 사람이 조치할 일이 아니라 error 가 아닌 warn
            log.warn("알림 분류 실패, 미분류로 둡니다: {}", e.toString());
            return Optional.empty();
        }
    }

    /**
     * 문자 한 건을 모델에 보내고 답 원문을 그대로 돌려준다. 호출 실패는 예외로 던진다 - 평가 도구가 실패를 따로 센다.
     *
     * <p>disasterType : 재난 유형 ("화재")
     * <p>message : 재난문자 본문 ("양평사거리 화재 발생")
     *
     * <p>(유형, 본문) -> (답 원문, 입력 토큰, 출력 토큰)
     * <p>예 : ("화재", "양평사거리 화재 발생") -> ("INCIDENT", 1200, 3)
     */
    public Answer ask(String disasterType, String message) {
        requirePrompt();
        // 프롬프트 + 예시 뒤에 이번 알림을 마지막 user 메시지로 붙여 호출한다
        List<Message> messages = new ArrayList<>(basePrompt);                   // 공용 목록을 건드리지 않게 복사한다
        // 이번 알림을 "[유형:화재] 본문" 형태의 user 메시지로 만들어 맨 끝에 붙인다.
        // 앞의 예시(few-shot)와 같은 형식이라 모델이 예시처럼 INCIDENT/ADVISORY 한 단어로 답한다.
        messages.add(new UserMessage(userText(disasterType, message)));
        // 시스템 프롬프트 + 예시 + 이번 질문에 모델 옵션을 붙여 동기로 요청한다(수집 루프가 이 시간만큼 멈춘다)
        ChatResponse response = chatModel.call(new Prompt(messages, options));
        Usage usage = response.getMetadata().getUsage();                        // 평가 도구가 비용을 셀 때 쓴다
        return new Answer(response.getResult().getOutput().getText(),
                usage.getPromptTokens(), usage.getCompletionTokens());
    }

    /** 요청에 붙이는 호출 옵션. 평가 결과에 남긴다. */
    public OpenAiChatOptions options() {
        return options;
    }

    /**
     * 시스템 프롬프트와 예시 전체의 SHA-256. 프롬프트가 다른 평가 결과를 비교하지 않으려고 남긴다.
     *
     * <p>[(역할, 글)] -> 16진수 64자
     * <p>예 : system-prompt.txt 에 한 글자를 더하면 -> 다른 값
     */
    public String promptHash() {
        requirePrompt();
        StringBuilder text = new StringBuilder();
        basePrompt.forEach(m -> text.append(m.getMessageType()).append('\0').append(m.getText()).append('\0'));
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private void requirePrompt() {
        if (basePrompt == null) {
            throw new IllegalStateException("알림 분류 프롬프트를 읽지 못했습니다");
        }
    }

    /**
     * classpath 의 시스템 프롬프트와 few-shot 예시를 읽어 모델에 보낼 메시지 목록을 만든다.
     * <p>예: shots.json 의 예시 1건 → UserMessage("[유형:화재] 금일 09:07경 …"), AssistantMessage("INCIDENT") 두 개
     */
    // 입력 데이터 -> 출력
    // system-prompt.txt (분류 규칙 글) -> SystemMessage 1개로 변환 -> 목록 맨 앞
    // shots.json 예시 1건 {"type":"화재","message":"금일 09:07경 …","answer":"INCIDENT"} -> UserMessage("[유형:화재] 금일 09:07경 …") + AssistantMessage("INCIDENT") -> 목록에 이어 붙음
    // 출력: 바뀌지 않는 메시지 목록 [System, User, Assistant, User, Assistant, …]
    private List<Message> loadBasePrompt() throws Exception {
        List<Message> messages = new ArrayList<>();
        try (InputStream in = new ClassPathResource("alert-kind/system-prompt.txt").getInputStream()) {
            messages.add(new SystemMessage(new String(in.readAllBytes(), StandardCharsets.UTF_8))); // 분류 규칙을 맨 앞에 둔다
        }
        try (InputStream in = new ClassPathResource("alert-kind/shots.json").getInputStream()) {
            for (JsonNode shot : new ObjectMapper().readTree(in)) {             // 예시 한 건씩
                messages.add(new UserMessage(userText(shot.get("type").asText(), shot.get("message").asText()))); // 예시 질문
                messages.add(new AssistantMessage(shot.get("answer").asText()));                                  // 예시 정답
            }
        }
        return List.copyOf(messages);                                           // 이후 바뀌지 않는 목록으로 굳힌다
    }

    /**
     * 모델에 보낼 한 건의 질문 문장을 만든다. 예시와 실제 입력이 같은 형식·공백 정규화를 쓰도록 한 곳에서 만든다.
     * <p>예: userText("화재", "양평사거리  화재\n발생") → "[유형:화재] 양평사거리 화재 발생"
     */
    private static String userText(String type, String message) {
        return "[유형:" + type + "] " + message.replaceAll("\\s+", " ").trim(); // 연속 공백·줄바꿈을 한 칸으로 줄인다
    }
}
