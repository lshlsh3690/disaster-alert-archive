package com.disaster.alert.alertapi.domain.disasteralert.tool;

import com.disaster.alert.alertapi.domain.disasteralert.model.AlertKind;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 사건/비사건 사람 라벨 읽기(alert_kind_label 테이블). 분류기 평가({@link AlertKindEvalTool})가 쓴다.
 *
 * <p>label 은 {@code 사건|특보|안내|비사건|UNSURE}. 특보·안내는 비사건으로 합치고 UNSURE 는 뺀다.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class AlertKindLabels {

    /**
     * 라벨 셋을 읽어 알림마다 라벨 하나를 정한다.
     *
     * <p>datasets : 평가 대상 셋 ([val, test, r]). 뒤 셋이 같은 id 를 덮어쓴다
     * <p>overrideDatasets : 재판정 셋 ([recheck]). 평가 대상에 이미 있는 id 의 라벨만 바꾸고 새 id 는 더하지 않는다
     *
     * <p>(셋 이름, 재판정 셋 이름) -> 알림 id -> 라벨
     * <p>예 : val 의 7 = 사건, recheck 의 7 = 비사건 -> 7 = ADVISORY
     */
    public static Map<Long, AlertKind> read(JdbcTemplate jdbc, List<String> datasets, List<String> overrideDatasets) {
        return merge(datasets.stream().map(d -> rows(jdbc, d)).toList(),
                overrideDatasets.stream().map(d -> rows(jdbc, d)).toList());
    }

    static Map<Long, AlertKind> merge(List<Map<Long, String>> base, List<Map<Long, String>> override) {
        Map<Long, AlertKind> human = new LinkedHashMap<>();
        base.forEach(set -> set.forEach((id, label) -> human.put(id, toKind(label))));
        Map<Long, AlertKind> replaced = new LinkedHashMap<>();
        override.forEach(set -> set.forEach((id, label) -> replaced.put(id, toKind(label))));
        replaced.forEach((id, kind) -> {
            if (human.containsKey(id)) {
                human.put(id, kind);
            }
        });
        // UNSURE(null)는 재판정까지 덮은 뒤에 뺀다
        human.values().removeIf(v -> v == null);
        return human;
    }

    private static Map<Long, String> rows(JdbcTemplate jdbc, String dataset) {
        Map<Long, String> rows = new LinkedHashMap<>();
        jdbc.query("SELECT disaster_alert_id, label FROM alert_kind_label WHERE dataset = ? ORDER BY disaster_alert_id",
                rs -> {
                    rows.put(rs.getLong(1), rs.getString(2));
                }, dataset);
        // 이름을 잘못 쓰면 0건으로 조용히 끝나지 않게 멈춘다
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("alert_kind_label 에 없는 라벨 셋입니다: " + dataset);
        }
        return rows;
    }

    /** 사람 라벨 → 저장 값. 특보·안내는 비사건으로 합친다. UNSURE 는 null(평가에서 뺌). */
    private static AlertKind toKind(String label) {
        return switch (label) {
            case "사건" -> AlertKind.INCIDENT;
            case "특보", "안내", "비사건" -> AlertKind.ADVISORY;
            case "UNSURE" -> null;
            default -> throw new IllegalArgumentException("알 수 없는 라벨 '" + label + "'");
        };
    }
}
