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
import org.springframework.transaction.UnexpectedRollbackException;

import java.util.List;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 한 알림의 클러스터링이 예외로 끝나도 같은 수집 사이클의 다음 알림은 번역·알림·분류·클러스터링을 모두 거친다.
 * <p>예: 새 알림 [1, 2], 1번 클러스터링이 커밋 때 실패 → 2번도 clusterNewAlert 까지 불린다
 */
class DisasterFetchSchedulerClusteringFailureTest {

    private final DisasterOpenApiClient openApiClient = mock(DisasterOpenApiClient.class);
    private final DisasterAlertService alertService = mock(DisasterAlertService.class);
    private final TranslationService translationService = mock(TranslationService.class);
    private final AlertNotificationService notificationService = mock(AlertNotificationService.class);
    private final AlertKindService alertKindService = mock(AlertKindService.class);
    private final EventClusteringService clusteringService = mock(EventClusteringService.class);

    @Test
    @DisplayName("1번 알림 클러스터링이 예외를 던져도 2번 알림은 끝까지 처리된다")
    void clusteringFailure_doesNotStopNextAlert() {
        DisasterFetchScheduler scheduler = new DisasterFetchScheduler(openApiClient, mock(HealthcheckPingClient.class),
                alertService, translationService, notificationService, alertKindService, clusteringService);
        when(openApiClient.fetchData()).thenReturn("응답");
        when(alertService.saveData("응답")).thenReturn(new SaveResult(true, List.of(1L, 2L)));
        doThrow(new UnexpectedRollbackException("rollback-only")).when(clusteringService).clusterNewAlert(1L);

        scheduler.fetchAndSaveDisasterAlerts();

        verify(translationService).translateAndSaveAsync(2L);
        verify(notificationService).triggerNotification(2L);
        verify(alertKindService).classifyAndSave(2L);
        verify(clusteringService).clusterNewAlert(2L);
    }
}
