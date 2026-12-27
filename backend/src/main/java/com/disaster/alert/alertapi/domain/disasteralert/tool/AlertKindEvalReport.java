package com.disaster.alert.alertapi.domain.disasteralert.tool;

import com.disaster.alert.alertapi.domain.disasteralert.model.AlertKind;
import com.disaster.alert.alertapi.domain.disasteralert.model.AlertKindScore;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 분류 평가 1회의 결과. 그대로 JSON 파일이 된다. 본문은 담지 않는다. 순수 로직.
 *
 * <p>wrong = incidentAsAdvisory + advisoryAsIncident. unclassified(답을 못 읽음)와 callFailures 는 wrong 에 넣지 않는다.
 */
public record AlertKindEvalReport(String model, Options options, String promptHash, String evalSetHash,
                                  int total, int wrong, int incidentAsAdvisory, int advisoryAsIncident,
                                  int unclassified, int callFailures, long inputTokens, long outputTokens,
                                  List<Long> notInDb, List<Row> rows) {

    /** 요청에 붙인 호출 옵션. reasoningEffort 가 null 이면 보내지 않은 것이다. */
    public record Options(Double temperature, String reasoningEffort, Integer maxCompletionTokens) {
    }

    /** 문자 한 건. answer 는 모델 답 원문, predicted 는 그 답을 읽은 값(못 읽으면 null). */
    public record Row(long id, String type, AlertKind truth, String answer, AlertKind predicted, boolean callFailed) {
    }

    /** 평가 셋의 한 건. 해시를 만드는 데만 쓴다. */
    public record Case(long id, String type, String message, AlertKind truth) {
    }

    /**
     * 문자별 결과를 세어 결과 객체를 만든다.
     *
     * <p>[Row] -> 건수를 채운 결과
     * <p>예 : (정답 ADVISORY, 답 INCIDENT) 1건 -> wrong 1, advisoryAsIncident 1
     */
    public static AlertKindEvalReport of(String model, Options options, String promptHash, String evalSetHash,
                                         List<Long> notInDb, List<Row> rows, long inputTokens, long outputTokens) {
        // 호출 실패는 미분류와 따로 센다
        AlertKindScore.Result score = AlertKindScore.score(rows.stream().filter(r -> !r.callFailed())
                .map(r -> new AlertKindScore.Item(r.id(), r.truth(), r.predicted())).toList());
        int callFailures = (int) rows.stream().filter(Row::callFailed).count();
        int incidentAsAdvisory = score.incidentAsAdvisory().size();
        int advisoryAsIncident = score.advisoryAsIncident().size();
        return new AlertKindEvalReport(model, options, promptHash, evalSetHash, rows.size(),
                incidentAsAdvisory + advisoryAsIncident, incidentAsAdvisory, advisoryAsIncident,
                score.failed().size(), callFailures, inputTokens, outputTokens, notInDb, rows);
    }

    /**
     * 평가 셋의 SHA-256. 문자나 정답이 달라진 결과끼리 비교하지 않으려고 남긴다.
     *
     * <p>[(id, 유형, 본문, 정답)] -> id 순으로 이어 붙인 16진수 64자
     * <p>예 : 정답 하나를 INCIDENT -> ADVISORY 로 바꾸면 -> 다른 값
     */
    public static String evalSetHash(List<Case> cases) {
        StringBuilder text = new StringBuilder();
        cases.stream().sorted(Comparator.comparingLong(Case::id)).forEach(c -> text.append(c.id()).append('\0')
                .append(c.type()).append('\0').append(c.message()).append('\0').append(c.truth()).append('\0'));
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 건수 요약. */
    public String summary() {
        return "- 모델 " + model + " (temperature " + options.temperature() + ", reasoning_effort "
                + options.reasoningEffort() + "), " + total + "건, DB 에 없어 제외 " + notInDb.size() + "건\n"
                + "- 틀림 " + wrong + "건 (사건->비사건 " + incidentAsAdvisory + ", 비사건->사건 " + advisoryAsIncident + ")\n"
                + "- 분류 실패(미분류) " + unclassified + "건, 호출 실패 " + callFailures + "건\n"
                + "- 토큰 입력 " + inputTokens + ", 출력 " + outputTokens + "\n";
    }

    /**
     * 결과 둘의 건수를 나란히 놓고 답이 갈린 문자를 뽑는다. 프롬프트나 평가 셋이 다르면 비교하지 않는다.
     *
     * <p>a : 기준 결과
     * <p>b : 견줄 결과
     *
     * <p>(a, b) -> 비교 글
     * <p>예 : 7번에 a 는 ADVISORY, b 는 INCIDENT -> "7 [산불] 정답=ADVISORY ADVISORY -> INCIDENT"
     */
    public static String compare(AlertKindEvalReport a, AlertKindEvalReport b) {
        if (!a.promptHash().equals(b.promptHash())) {
            throw new IllegalArgumentException("프롬프트 해시가 달라 비교하지 않습니다: " + a.promptHash() + " / " + b.promptHash());
        }
        if (!a.evalSetHash().equals(b.evalSetHash())) {
            throw new IllegalArgumentException("평가 셋 해시가 달라 비교하지 않습니다: " + a.evalSetHash() + " / " + b.evalSetHash());
        }
        Map<Long, Row> others = b.rows().stream().collect(Collectors.toMap(Row::id, Function.identity()));
        List<String> diffs = new ArrayList<>();
        for (Row row : a.rows()) {
            Row other = others.get(row.id());
            // 한쪽이라도 호출에 실패한 문자는 답이 갈린 것으로 보지 않는다(실패 수는 요약에 있다)
            if (!row.callFailed() && !other.callFailed() && row.predicted() != other.predicted()) {
                diffs.add("  " + row.id() + " [" + row.type() + "] 정답=" + row.truth() + " "
                        + row.predicted() + " -> " + other.predicted());
            }
        }
        return a.summary() + b.summary() + "답이 갈린 문자 " + diffs.size() + "건\n" + String.join("\n", diffs);
    }
}
