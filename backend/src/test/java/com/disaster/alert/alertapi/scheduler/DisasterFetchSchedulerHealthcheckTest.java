package com.disaster.alert.alertapi.scheduler;

import com.disaster.alert.alertapi.api.DisasterOpenApiClient;
import com.disaster.alert.alertapi.api.HealthcheckPingClient;
import com.disaster.alert.alertapi.domain.disasteralert.dto.SaveResult;
import com.disaster.alert.alertapi.domain.disasteralert.service.AlertKindService;
import com.disaster.alert.alertapi.domain.disasteralert.service.DisasterAlertService;
import com.disaster.alert.alertapi.domain.event.service.EventClusteringService;
import com.disaster.alert.alertapi.domain.notification.service.AlertNotificationService;
import com.disaster.alert.alertapi.global.translation.TranslationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DisasterFetchSchedulerHealthcheckTest {

    private final DisasterOpenApiClient openApiClient = mock(DisasterOpenApiClient.class);
    private final HealthcheckPingClient pingClient = mock(HealthcheckPingClient.class);
    private final DisasterAlertService alertService = mock(DisasterAlertService.class);
    private final TranslationService translationService = mock(TranslationService.class);
    private final DisasterFetchScheduler scheduler = new DisasterFetchScheduler(openApiClient, pingClient, alertService,
            translationService, mock(AlertNotificationService.class), mock(AlertKindService.class),
            mock(EventClusteringService.class));

    @Test
    @DisplayName("새 문자가 0건이어도 수집에 성공했으면 ping 을 보낸다")
    void successWithoutNewAlerts_pings() {
        when(openApiClient.fetchData()).thenReturn("응답");
        when(alertService.saveData("응답")).thenReturn(new SaveResult(true, List.of()));

        // 호출 : 수집 한 사이클을 돌린다
        scheduler.fetchAndSaveDisasterAlerts();

        verify(pingClient).ping();
    }

    @Test
    @DisplayName("오래 걸릴 수 있는 알림별 처리보다 먼저 ping 을 보낸다")
    void pingsBeforeProcessingAlerts() {
        when(openApiClient.fetchData()).thenReturn("응답");
        when(alertService.saveData("응답")).thenReturn(new SaveResult(true, List.of(1L)));

        // 호출 : 새 문자 1건이 있는 사이클을 돌린다
        scheduler.fetchAndSaveDisasterAlerts();

        // ping 이 1번 문자의 번역보다 먼저다
        InOrder order = inOrder(pingClient, translationService);
        order.verify(pingClient).ping();
        order.verify(translationService).translateAndSaveAsync(1L);
    }

    @Test
    @DisplayName("저장 결과가 실패면 ping 을 보내지 않고, 저장된 문자는 그대로 처리한다")
    void failedSave_doesNotPing() {
        when(openApiClient.fetchData()).thenReturn("응답");
        // 새 문자 중 1번만 저장된 실패
        when(alertService.saveData("응답")).thenReturn(new SaveResult(false, List.of(1L)));

        // 호출 : 저장에 실패한 사이클을 돌린다
        scheduler.fetchAndSaveDisasterAlerts();

        verify(pingClient, never()).ping();
        verify(translationService).translateAndSaveAsync(1L);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = " ")
    @DisplayName("API 응답이 없거나 비었으면 ping 을 보내지 않는다")
    void noResponse_doesNotPing(String raw) {
        when(openApiClient.fetchData()).thenReturn(raw);

        // 호출 : 응답을 받지 못한 사이클을 돌린다
        scheduler.fetchAndSaveDisasterAlerts();

        verify(pingClient, never()).ping();
    }

    @Test
    @DisplayName("파싱 실패처럼 저장이 예외로 끝나면 ping 을 보내지 않는다")
    void saveThrows_doesNotPing() {
        when(openApiClient.fetchData()).thenReturn("응답");
        when(alertService.saveData("응답")).thenThrow(new IllegalStateException("파싱 실패"));

        // 호출 : 예외는 예전처럼 그대로 올라온다
        assertThatThrownBy(scheduler::fetchAndSaveDisasterAlerts).isInstanceOf(IllegalStateException.class);

        verify(pingClient, never()).ping();
    }
}
