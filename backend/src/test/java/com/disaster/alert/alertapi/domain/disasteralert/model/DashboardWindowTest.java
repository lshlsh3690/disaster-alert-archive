package com.disaster.alert.alertapi.domain.disasteralert.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("DashboardWindow 대시보드 기간")
class DashboardWindowTest {

    @DisplayName("오늘은 그날 0시, 최근 7일은 오늘을 포함해 6일 전 0시부터다")
    @ParameterizedTest(name = "{0} → 오늘 {1}, 최근 7일 {2}")
    @CsvSource({
            "2026-12-24, 2026-12-24T00:00, 2026-12-18T00:00",
            "2026-01-03, 2026-01-03T00:00, 2025-12-28T00:00", // 해가 바뀌는 범위
            "2028-03-02, 2028-03-02T00:00, 2028-02-25T00:00", // 윤년 2월 29일을 지나는 범위
    })
    void startsAtKstMidnight(LocalDate kstToday, LocalDateTime todayStart, LocalDateTime weekStart) {
        DashboardWindow window = DashboardWindow.of(kstToday);

        assertThat(window.todayStart()).isEqualTo(todayStart);
        assertThat(window.weekStart()).isEqualTo(weekStart);
    }
}
