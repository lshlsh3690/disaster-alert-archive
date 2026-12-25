package com.disaster.alert.alertapi.domain.disasteralert.service;

import com.disaster.alert.alertapi.domain.disasteralert.dto.AlertSummary;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterLevel;
import com.disaster.alert.alertapi.domain.disasteralert.repository.DisasterAlertRepository;
import com.disaster.alert.alertapi.domain.event.model.DisasterEvent;
import com.disaster.alert.alertapi.domain.event.model.MergeMethod;
import com.disaster.alert.alertapi.domain.event.repository.DisasterEventRepository;
import com.disaster.alert.alertapi.global.testsupport.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** sn 조회 쿼리의 값이 요약 객체로 빠짐없이 옮겨지는지 실제 Postgres 로 확인한다. */
@IntegrationTest
@Transactional
class DisasterAlertQueryServiceTest {

    private static final LocalDateTime AT = LocalDateTime.of(1999, 5, 1, 10, 0);

    @Autowired
    private DisasterAlertQueryService queryService;
    @Autowired
    private DisasterAlertRepository alertRepository;
    @Autowired
    private DisasterEventRepository eventRepository;

    @Test
    @DisplayName("사건에 묶인 알림은 모든 값과 사건의 대표 알림 sn 을 돌려준다")
    void mapsEveryColumn() {
        DisasterEvent event = eventRepository.saveAndFlush(DisasterEvent.builder()
                .eventTitle("조회 테스트").primaryDisasterType("호우").primaryRegionName("경상북도 청도군")
                .firstAlertAt(AT).lastAlertAt(AT.plusHours(1)).alertCount(2).cooldownHours(72).build());
        save(990_000_201L, "첫 알림", AT, null, event, 1);
        DisasterAlert second = save(990_000_202L, "둘째 알림", AT.plusHours(1), DisasterLevel.LEVEL_1, event, 2);

        AlertSummary lookup = queryService.findAlertSummary(990_000_202L).orElseThrow();

        assertThat(lookup).isEqualTo(new AlertSummary(second.getId(), 990_000_202L, "둘째 알림", AT.plusHours(1),
                "호우", DisasterLevel.LEVEL_1.getDescription(), event.getId(), 990_000_201L));
    }

    @Test
    @DisplayName("사건에 묶이지 않고 단계도 없는 알림은 해당 값이 null 이고, 없는 sn 은 빈 값")
    void nullColumnsAndMissingSn() {
        DisasterAlert alone = save(990_000_203L, "혼자", AT, null, null, 0);

        assertThat(queryService.findAlertSummary(990_000_203L)).contains(
                new AlertSummary(alone.getId(), 990_000_203L, "혼자", AT, "호우", (String) null, null, null));
        assertThat(queryService.findAlertSummary(990_000_999L)).isEmpty();
    }

    private DisasterAlert save(long sn, String message, LocalDateTime at, DisasterLevel level,
                               DisasterEvent event, int sequence) {
        DisasterAlert alert = DisasterAlert.builder()
                .sn(sn).message(message).disasterType("호우").emergencyLevel(level).createdAt(at).build();
        if (event != null) {
            alert.assignToEvent(event, sequence, null, MergeMethod.SEED);
        }
        return alertRepository.saveAndFlush(alert);
    }
}
