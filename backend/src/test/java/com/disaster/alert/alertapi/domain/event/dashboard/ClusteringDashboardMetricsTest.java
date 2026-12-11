package com.disaster.alert.alertapi.domain.event.dashboard;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class ClusteringDashboardMetricsTest {

    @Test
    void 범위의_모든_날이_최신_날짜_먼저로_나온다() {
        assertThat(ClusteringDashboardMetrics.fillDays(LocalDate.of(2001, 3, 1), LocalDate.of(2001, 3, 3)))
                .containsExactly(LocalDate.of(2001, 3, 3), LocalDate.of(2001, 3, 2), LocalDate.of(2001, 3, 1));
    }
}
