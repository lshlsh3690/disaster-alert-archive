package com.disaster.alert.alertapi.domain.event.comparison;

import com.disaster.alert.alertapi.domain.event.evaluation.AlertPlaceFacts;
import com.disaster.alert.alertapi.domain.event.evaluation.AlertSnapshot;
import com.disaster.alert.alertapi.domain.event.evaluation.PlaceDirectoryBuilder;
import com.disaster.alert.alertapi.domain.event.evaluation.PlaceDirectoryBuilder.AdjacencyRow;
import com.disaster.alert.alertapi.domain.event.evaluation.PlaceDirectoryBuilder.DistrictRow;
import com.disaster.alert.alertapi.domain.event.judge.ClusteringJudge.JudgeAlert;
import com.disaster.alert.alertapi.domain.event.judge.ClusteringJudge.JudgeInput;
import com.disaster.alert.alertapi.domain.event.judge.JudgePromptBridge;
import com.disaster.alert.alertapi.domain.event.model.AnimalIdentity;
import com.disaster.alert.alertapi.domain.event.model.FireLocation;
import com.disaster.alert.alertapi.domain.event.model.MissingPersonIdentity;
import com.disaster.alert.alertapi.domain.event.service.EventLLMDecisionService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 평가 셋 라벨(JSON)과 DB 스냅샷(export_model_comparison_input.sql)으로 판사·폴백 문제를 만든다.
 * 외부 호출과 DB 접속이 없다.
 */
public class ComparisonInputs {

    // application.yml 의 clustering.merge-max-distance 와 llm-fallback.distance-ceil. 이 구간의 쌍만 운영 폴백이 LLM 에 묻는다.
    static final double MERGE_MAX_DISTANCE = 0.191;
    static final double FALLBACK_DISTANCE_CEIL = 0.361;
    // application.yml 의 clustering.regional-types, max-region-span, candidate-window-hours
    private static final List<String> REGIONAL_TYPES = List.of("산불", "산사태", "홍수", "호우");
    private static final int MAX_REGION_SPAN = 10;
    private static final long CANDIDATE_WINDOW_HOURS = 336;
    // application.yml 의 llm-fallback.accident-types
    private static final List<String> ACCIDENT_TYPES = Arrays.asList(
            "기타,화재,산불,붕괴,교통사고,교통통제,교통,환경오염사고,정전,통신,테러,지진,지진해일,수도".split(","));

    private final List<JsonNode> labels = new ArrayList<>();
    private final Map<Long, AlertSnapshot> alerts = new HashMap<>();
    private final Map<String, String> regionNames = new HashMap<>();
    private final Map<String, Double> distances = new HashMap<>();
    private final AlertPlaceFacts facts;

    public ComparisonInputs(Path labelFile, Path snapshotFile) throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        mapper.readTree(labelFile.toFile()).forEach(labels::add);
        JsonNode snapshot = mapper.readTree(snapshotFile.toFile());

        for (JsonNode a : snapshot.get("alerts")) {
            List<String> codes = new ArrayList<>();
            a.get("sigunguCodes").forEach(c -> codes.add(c.asText()));
            alerts.put(a.get("id").asLong(), new AlertSnapshot(a.get("id").asLong(),
                    LocalDateTime.parse(a.get("sentAt").asText()), text(a, "type"), a.get("message").asText(), codes));
        }
        List<DistrictRow> districts = new ArrayList<>();
        for (JsonNode d : snapshot.get("districts")) {
            String code = d.get("code").asText();
            districts.add(new DistrictRow(code, d.get("name").asText(), d.get("active").asBoolean()));
            regionNames.putIfAbsent(code.substring(0, 5), d.get("name").asText());
        }
        List<AdjacencyRow> adjacency = new ArrayList<>();
        snapshot.get("adjacency").forEach(e -> adjacency.add(
                new AdjacencyRow(e.get("code").asText(), e.get("neighbor").asText())));
        for (JsonNode d : snapshot.get("distances")) {
            if (!d.get("distance").isNull()) {
                distances.put(d.get("a").asLong() + "-" + d.get("b").asLong(), d.get("distance").asDouble());
            }
        }
        facts = new AlertPlaceFacts(PlaceDirectoryBuilder.build(districts, adjacency));
    }

    private static String text(JsonNode node, String field) {
        return node.get(field).isNull() ? null : node.get(field).asText();
    }

    /** 역할의 문제 목록. 사람 라벨 UNSURE 는 정답이 없어 묻지 않는다. */
    public List<Case> cases(Role role) {
        List<Case> result = new ArrayList<>();
        for (JsonNode pair : labels) {
            String label = pair.get("label").asText();
            if (label.equals("UNSURE")) {
                continue;
            }
            AlertSnapshot a = alert(pair.get("a").get("id").asLong());
            AlertSnapshot b = alert(pair.get("b").get("id").asLong());
            String id = a.id() + "-" + b.id();
            if (role == Role.JUDGE) {
                result.add(new Case(id, Answer.valueOf(label), true, judgePrompt(a, b)));
            } else if (reachesFallback(a, b)) {
                Double distance = distances.get(id);
                boolean borderline = distance != null && distance > MERGE_MAX_DISTANCE && distance <= FALLBACK_DISTANCE_CEIL;
                result.add(new Case(id, Answer.valueOf(label), borderline, fallbackPrompt(a, b)));
            }
        }
        return result;
    }

    private AlertSnapshot alert(long id) {
        AlertSnapshot alert = alerts.get(id);
        if (alert == null) {
            throw new IllegalStateException("스냅샷에 없는 알림이 라벨에 있습니다: " + id);
        }
        return alert;
    }

    private String judgePrompt(AlertSnapshot a, AlertSnapshot b) {
        return JudgePromptBridge.prompt(new JudgeInput(judgeAlert(a), judgeAlert(b), facts.compare(a, b)));
    }

    private JudgeAlert judgeAlert(AlertSnapshot s) {
        List<String> names = s.sigunguCodes().stream().map(c -> regionNames.getOrDefault(c, c)).toList();
        return new JudgeAlert(s.sentAt(), s.type(), names, s.message(), facts.analyze(s));
    }

    // 운영(EventClusteringService.doCluster)이 늦게 온 알림을 폴백까지 보내고, 먼저 온 알림의 이벤트를 후보로 남기는 쌍.
    // 거리 조건은 decisive 로 따로 본다.
    private static boolean reachesFallback(AlertSnapshot a, AlertSnapshot b) {
        boolean aFirst = !a.sentAt().isAfter(b.sentAt());
        AlertSnapshot earlier = aFirst ? a : b;
        AlertSnapshot later = aFirst ? b : a;
        Duration gap = Duration.between(earlier.sentAt(), later.sentAt());
        return isAccident(earlier) && isAccident(later)
                && a.sigunguCodes().stream().anyMatch(b.sigunguCodes()::contains)
                // 광역 발송은 폴백 전에 광역 경로로 가고, 광역 이벤트는 후보에서도 빠진다
                && earlier.sigunguCodes().size() <= MAX_REGION_SPAN && later.sigunguCodes().size() <= MAX_REGION_SPAN
                && gap.toHours() < CANDIDATE_WINDOW_HOURS
                // 다른 장소의 화재는 후보에서 뺀다(후보 이벤트에 그 문자 하나만 있다고 본다)
                && !FireLocation.conflicts(later.type(), later.message(), List.of(earlier.message()), gap);
    }

    // 사고성 유형이면서 앞 경로(실종자·동물·지역 한정 유형)에서 끝나지 않는 알림
    private static boolean isAccident(AlertSnapshot s) {
        if (s.type() == null || !ACCIDENT_TYPES.contains(s.type()) || REGIONAL_TYPES.contains(s.type())) {
            return false;
        }
        return !s.type().equals("기타")
                || (AnimalIdentity.species(s.message()) == null && !MissingPersonIdentity.isPerson(s.message()));
    }

    // 늦게 온 알림이 대상, 먼저 온 알림이 후보 이벤트의 대표 문자다. 프롬프트는 운영 서비스가 만드는 것을 가로챈다.
    private static String fallbackPrompt(AlertSnapshot a, AlertSnapshot b) {
        boolean aFirst = !a.sentAt().isAfter(b.sentAt());
        AlertSnapshot earlier = aFirst ? a : b;
        AlertSnapshot later = aFirst ? b : a;
        StringBuilder captured = new StringBuilder();
        pick(prompt -> {
            captured.append(prompt);
            return "NONE";
        }, later.message(), earlier.message());
        return captured.toString();
    }

    /**
     * 폴백의 원응답을 운영 파서로 해석한다. 운영 파서가 NONE 도 후보 번호도 못 읽는 답은 형식 실패다.
     * <p>예: "1" → SAME, "NONE" → DIFF, "같은 사건" → FORMAT_FAILURE
     */
    static Answer parseFallback(String raw) {
        if (pick(prompt -> raw, "대상", "후보") != null) {
            return Answer.SAME;
        }
        return raw != null && raw.toUpperCase().contains("NONE") ? Answer.DIFF : Answer.FORMAT_FAILURE;
    }

    private interface Replier {
        String reply(String prompt);
    }

    private static Integer pick(Replier replier, String target, String candidate) {
        ChatModel model = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                String reply = replier.reply(prompt.getContents());
                return new ChatResponse(List.of(new Generation(new AssistantMessage(reply == null ? "" : reply))));
            }
        };
        return new EventLLMDecisionService(model).pickSameGeneralIncident(target,
                List.of(new EventLLMDecisionService.Candidate(1L, candidate)));
    }
}
