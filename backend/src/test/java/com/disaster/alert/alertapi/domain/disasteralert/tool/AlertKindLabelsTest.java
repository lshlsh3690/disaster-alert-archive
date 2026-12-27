package com.disaster.alert.alertapi.domain.disasteralert.tool;

import com.disaster.alert.alertapi.domain.disasteralert.model.AlertKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class AlertKindLabelsTest {

    @Test
    @DisplayName("재판정 셋은 대상에 있는 알림의 라벨만 덮고, UNSURE 는 덮은 뒤에 뺀다")
    void overrideReplacesOnlyExistingIds() {
        Map<Long, String> val = Map.of(1L, "사건", 2L, "특보", 3L, "UNSURE", 4L, "안내");
        Map<Long, String> recheck = Map.of(1L, "비사건", 3L, "사건", 4L, "UNSURE", 9L, "사건");

        // 재판정 없음 : 특보·안내 -> 비사건, UNSURE(3) 는 빠짐
        assertThat(AlertKindLabels.merge(List.of(val), List.of())).containsExactlyInAnyOrderEntriesOf(
                Map.of(1L, AlertKind.INCIDENT, 2L, AlertKind.ADVISORY, 4L, AlertKind.ADVISORY));
        // 재판정 : 1 -> 비사건, 3 -> 사건(UNSURE 가 살아남), 4 -> 빠짐, 9 는 대상에 없어 더하지 않음
        assertThat(AlertKindLabels.merge(List.of(val), List.of(recheck))).containsExactlyInAnyOrderEntriesOf(
                Map.of(1L, AlertKind.ADVISORY, 2L, AlertKind.ADVISORY, 3L, AlertKind.INCIDENT));
    }

    @Test
    @DisplayName("없는 라벨 셋 이름은 0건으로 넘어가지 않고 멈춘다")
    void rejectsUnknownDataset() {
        // 조회 결과 없음 -> 예외
        assertThatThrownBy(() -> AlertKindLabels.read(mock(JdbcTemplate.class), List.of("vall"), List.of()))
                .hasMessageContaining("vall");
    }
}
