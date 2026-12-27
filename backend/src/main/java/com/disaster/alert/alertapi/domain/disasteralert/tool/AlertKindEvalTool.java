package com.disaster.alert.alertapi.domain.disasteralert.tool;

import com.disaster.alert.alertapi.domain.disasteralert.model.AlertKind;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.domain.disasteralert.repository.DisasterAlertRepository;
import com.disaster.alert.alertapi.domain.disasteralert.service.AlertKindClassifier;
import com.disaster.alert.alertapi.global.util.ToolOptions;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 사건/비사건 분류기를 라벨과 대조해 결과를 파일과 로그로 남기는 평가 도구. 한 번 실행에 모델 하나만 잰다.
 * 실제 {@link AlertKindClassifier} 를 그대로 부르고 DB 에는 아무것도 저장하지 않는다. 라벨된 알림 1건당 LLM 1회 호출.
 *
 * <p><b>옵션</b>
 * <ul>
 *   <li>{@code --alert-kind-eval.labels=a.json,b.json}: 측정할 때 필수. {@code [{"id":..,"label":"사건|특보|안내|비사건|UNSURE"}]} 형식</li>
 *   <li>{@code --alert-kind-eval.override=recheck.json}: 선택. 같은 형식의 재판정 라벨, 앞 파일보다 우선</li>
 *   <li>{@code --alert-kind-eval.out=result.json}: 선택. 결과 파일. 없으면 evaluation/alert-kind/results/ 에 모델·시각 이름으로. 이미 있는 경로는 거절</li>
 *   <li>{@code --alert-kind-eval.compare=a.json,b.json}: 결과 파일 둘을 비교만 한다. LLM 을 부르지 않는다</li>
 *   <li>{@code --alert-kind.model}, {@code --alert-kind.reasoning-effort}: 잴 모델({@link AlertKindClassifier})</li>
 * </ul>
 * 알림 원문은 연결된 DB(평가 사본)에서 읽는다. 끝나면 앱을 종료한다.
 * <pre>
 * ./gradlew bootRun --args='--spring.profiles.active=alert-kind-eval --alert-kind-eval.labels=evaluation/datasets/alert-kind-val-labels.json --alert-kind-eval.override=evaluation/datasets/alert-kind-recheck-labels.json'
 * </pre>
 */
@Component
@Profile("alert-kind-eval")
@RequiredArgsConstructor
@Slf4j
public class AlertKindEvalTool implements ApplicationRunner {

    private static final int MESSAGE_PREVIEW = 80;
    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private final DisasterAlertRepository disasterAlertRepository;
    private final AlertKindClassifier alertKindClassifier;
    private final ConfigurableApplicationContext context;

    @Override
    public void run(ApplicationArguments args) {
        List<String> compared = ToolOptions.optionList(args, "alert-kind-eval.compare");
        if (compared.isEmpty()) {
            measure(args);
        } else if (compared.size() == 2) {
            log.info("분류 평가 비교\n{}", AlertKindEvalReport.compare(
                    read(Path.of(compared.get(0))), read(Path.of(compared.get(1)))));
        } else {
            throw new IllegalArgumentException("--alert-kind-eval.compare 에는 결과 파일 2개를 줍니다");
        }
        System.exit(SpringApplication.exit(context, () -> 0));
    }

    private void measure(ApplicationArguments args) {
        List<String> labelFiles = ToolOptions.optionList(args, "alert-kind-eval.labels");
        if (labelFiles.isEmpty()) {
            throw new IllegalArgumentException("--alert-kind-eval.labels 옵션이 필요합니다");
        }
        // 1) 라벨 읽기 — 재판정 파일은 평가 대상 id 의 라벨만 덮어쓰고, 모르겠음은 빠진다
        Map<Long, AlertKind> human = AlertKindLabelFiles.read(
                labelFiles, ToolOptions.optionList(args, "alert-kind-eval.override"));
        Path out = outPath(args);
        requireNewFile(out);   // 유료 호출을 다 하고 나서 못 쓰거나 앞 결과를 덮어쓰는 일이 없게 먼저 본다

        // 2) 원문은 DB 에서, 분류는 운영과 같은 분류기로(저장 안 함)
        Map<Long, DisasterAlert> alerts = disasterAlertRepository.findAllById(human.keySet()).stream()
                .collect(Collectors.toMap(DisasterAlert::getId, Function.identity()));
        log.info("AlertKindEvalTool 시작: 모델 {}, 라벨 {}건, DB 에서 찾은 알림 {}건 (LLM 호출 {}회)",
                alertKindClassifier.options().getModel(), human.size(), alerts.size(), alerts.size());
        AlertKindEvalReport report = evaluate(alertKindClassifier, human, alerts);

        // 3) 결과는 파일로, 요약은 로그로
        write(out, report);
        log.info("사건/비사건 분류 평가 결과 -> {}\n라벨 파일: {}\n{}{}", out.toAbsolutePath(),
                String.join(", ", labelFiles), report.summary(), mistakes(report, alerts));
    }

    /**
     * 라벨된 알림을 하나씩 분류기에 물어 결과를 만든다. 호출 실패는 세고 다음 문자로 넘어간다.
     *
     * <p>classifier : 운영 분류기
     * <p>human : 알림 id -> 라벨 (1 -> INCIDENT)
     * <p>alerts : 알림 id -> DB 에서 읽은 알림. 없는 id 는 결과의 notInDb 에 남긴다
     *
     * <p>(라벨, 알림) -> 결과
     * <p>예 : 라벨 1 = INCIDENT, 답 "ADVISORY" -> incidentAsAdvisory 1건
     */
    static AlertKindEvalReport evaluate(AlertKindClassifier classifier, Map<Long, AlertKind> human,
                                        Map<Long, DisasterAlert> alerts) {
        String promptHash = classifier.promptHash();   // 프롬프트를 못 읽었으면 호출 전에 멈춘다
        List<AlertKindEvalReport.Row> rows = new ArrayList<>();
        List<AlertKindEvalReport.Case> cases = new ArrayList<>();
        List<Long> notInDb = new ArrayList<>();
        long inputTokens = 0;
        long outputTokens = 0;
        for (Map.Entry<Long, AlertKind> label : human.entrySet()) {
            long id = label.getKey();
            DisasterAlert a = alerts.get(id);
            if (a == null) {
                log.warn("알림 {} 이 DB 에 없어 건너뜁니다", id);
                notInDb.add(id);
                continue;
            }
            cases.add(new AlertKindEvalReport.Case(id, a.getDisasterType(), a.getMessage(), label.getValue()));
            String answer = null;
            boolean callFailed = false;
            // 본문이 없으면 운영처럼 호출하지 않는다(답 없음 = 미분류)
            if (a.getMessage() != null && !a.getMessage().isBlank()) {
                try {
                    AlertKindClassifier.Answer response = classifier.ask(a.getDisasterType(), a.getMessage());
                    answer = response.text();
                    inputTokens += response.inputTokens();
                    outputTokens += response.outputTokens();
                } catch (RuntimeException e) {
                    log.warn("알림 {} 호출 실패: {}", id, e.toString());
                    callFailed = true;
                }
            }
            rows.add(new AlertKindEvalReport.Row(id, a.getDisasterType(), label.getValue(), answer,
                    AlertKind.fromModelAnswer(answer), callFailed));
        }
        OpenAiChatOptions options = classifier.options();
        return AlertKindEvalReport.of(options.getModel(),
                new AlertKindEvalReport.Options(options.getTemperature(), options.getReasoningEffort(),
                        options.getMaxCompletionTokens()),
                promptHash, AlertKindEvalReport.evalSetHash(cases), notInDb, rows, inputTokens, outputTokens);
    }

    // 예 : 이미 있는 파일이나 폴더 -> 예외, 없는 경로 -> 부모 폴더를 만든다
    static void requireNewFile(Path path) {
        if (Files.exists(path)) {
            throw new IllegalArgumentException("결과 파일 경로가 이미 있습니다. 다른 이름을 주세요: " + path);
        }
        createParent(path);
    }

    static void write(Path path, AlertKindEvalReport report) {
        createParent(path);
        try {
            JSON.writeValue(path.toFile(), report);
        } catch (IOException e) {
            throw new UncheckedIOException("결과 파일을 쓸 수 없습니다: " + path, e);
        }
    }

    static AlertKindEvalReport read(Path path) {
        try {
            return JSON.readValue(path.toFile(), AlertKindEvalReport.class);
        } catch (IOException e) {
            throw new UncheckedIOException("결과 파일을 읽을 수 없습니다: " + path, e);
        }
    }

    // 예 : 옵션 없음, 모델 gpt-6-luna -> evaluation/alert-kind/results/gpt-6-luna-20261227-153000.json
    private Path outPath(ApplicationArguments args) {
        return ToolOptions.optionList(args, "alert-kind-eval.out").stream().findFirst().map(Path::of)
                .orElseGet(() -> Path.of("evaluation/alert-kind/results", alertKindClassifier.options().getModel()
                        + "-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".json"));
    }

    private static void createParent(Path path) {
        try {
            Files.createDirectories(path.toAbsolutePath().getParent());
        } catch (IOException e) {
            throw new UncheckedIOException("결과 폴더를 만들 수 없습니다: " + path, e);
        }
    }

    // 틀린 문자는 본문 앞부분을 로그에만 보여 준다. 결과 파일에는 본문을 넣지 않는다(실종자 인적 사항)
    private static String mistakes(AlertKindEvalReport report, Map<Long, DisasterAlert> alerts) {
        StringBuilder sb = new StringBuilder();
        for (AlertKindEvalReport.Row row : report.rows()) {
            if (row.truth() == row.predicted()) {
                continue;
            }
            String msg = Objects.toString(alerts.get(row.id()).getMessage(), "(본문 없음)").replaceAll("\\s+", " ").trim();
            sb.append("  ").append(row.id()).append(" [").append(row.type()).append("] 정답=").append(row.truth())
                    .append(" 답=").append(row.callFailed() ? "호출 실패" : row.answer()).append(' ')
                    .append(msg, 0, Math.min(MESSAGE_PREVIEW, msg.length())).append('\n');
        }
        return sb.toString();
    }
}
