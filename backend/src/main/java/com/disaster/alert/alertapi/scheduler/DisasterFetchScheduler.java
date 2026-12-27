package com.disaster.alert.alertapi.scheduler;

import com.disaster.alert.alertapi.api.DisasterOpenApiClient;
import com.disaster.alert.alertapi.api.HealthcheckPingClient;
import com.disaster.alert.alertapi.domain.disasteralert.dto.SaveResult;
import com.disaster.alert.alertapi.domain.disasteralert.service.AlertKindService;
import com.disaster.alert.alertapi.domain.disasteralert.service.DisasterAlertService;
import com.disaster.alert.alertapi.domain.event.service.EventClusteringService;
import com.disaster.alert.alertapi.domain.notification.service.AlertNotificationService;
import com.disaster.alert.alertapi.global.translation.TranslationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class DisasterFetchScheduler {

    private final DisasterOpenApiClient openApiClient;
    private final HealthcheckPingClient healthcheckPingClient;
    private final DisasterAlertService alertService;
    private final TranslationService translationService;
    private final AlertNotificationService alertNotificationService;
    private final AlertKindService alertKindService;
    private final EventClusteringService eventClusteringService;

    // 매 1분마다 실행 한 사이클이 1분을 넘기면 cron 특성상 겹쳐 돌지 않고
    // 그 사이 지나간 실행 시점은 건너뛴다 — 스케줄러 스레드가 1개라 다른 @Scheduled 도 그동안 밀린다.
    @Scheduled(cron = "0 * * * * *")
    public void fetchAndSaveDisasterAlerts() {
        log.info("재난문자 수집 시작");

        // open api를 불러서 재난문자를 호출하여 문자열 형태로 만든다.
        String raw = openApiClient.fetchData();
        if (raw == null || raw.isBlank()) {
            log.warn("외부 API 응답이 없거나 비어 있어 저장을 건너뜁니다.");
            return;
        }

        // 호출된 String 타입 데이터를 저장한다.
        SaveResult result = alertService.saveData(raw);

        // 수집 성공 신호 : 아래 알림별 처리(LLM·임베딩 호출)는 오래 걸릴 수 있어 그 전에 보낸다
        if (result.succeeded()) {
            healthcheckPingClient.ping();
        }

        // 방금 저장된 새로운 재난안전문자들을 대상으로 실행
        result.savedIds().forEach(alertId -> {
            // 번역 비동기 처리
            translationService.translateAndSaveAsync(alertId);
            // FCM 알림 트리거
            alertNotificationService.triggerNotification(alertId);
            // 사건/비사건 분류 — 동기 LLM 호출이라 시간이 중요한 FCM 알림 뒤에 둔다.
            // 분류기·서비스가 모든 예외를 삼켜(실패는 null=미분류) 클러스터링을 막지 않는다. 지연은 OpenAI 호출 시간만큼이다.
            alertKindService.classifyAndSave(alertId);
            // 이벤트 클러스터링 (동물 탈출·출몰도 이 안의 동물 경로가 판정 순간에 처리한다)
            // clusterNewAlert 안의 try/catch 는 DB 예외를 막지 못한다 — 리포지토리 호출에서 난 예외가 트랜잭션을
            // 롤백 전용으로 표시해, 커밋 때 UnexpectedRollbackException 이 여기로 올라온다. 남은 알림을 계속 처리하도록 여기서 잡는다.
            try {
                eventClusteringService.clusterNewAlert(alertId);
            } catch (Exception e) {
                log.error("클러스터링 트랜잭션 실패 — alertId={} 건너뜀(백필 도구로 다시 묶을 수 있음)", alertId, e);
            }
        });
    }
}
