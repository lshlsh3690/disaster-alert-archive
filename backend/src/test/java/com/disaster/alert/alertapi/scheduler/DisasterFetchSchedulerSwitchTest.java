package com.disaster.alert.alertapi.scheduler;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.disaster.alert.alertapi.api.DisasterOpenApiClient;
import com.disaster.alert.alertapi.domain.disasteralert.service.AlertKindService;
import com.disaster.alert.alertapi.domain.disasteralert.service.DisasterAlertService;
import com.disaster.alert.alertapi.domain.event.service.EventClusteringService;
import com.disaster.alert.alertapi.domain.notification.service.AlertNotificationService;
import com.disaster.alert.alertapi.global.translation.TranslationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * 환경변수 DISASTER_ALERT_FETCH_ENABLED 가 실제 application.yml 자리표시자를 거쳐 수집을 켜고 끄는지 확인한다.
 * <p>예: DISASTER_ALERT_FETCH_ENABLED=false → 공공데이터 API 호출 없음, "수집 꺼짐" warn 1건
 */
class DisasterFetchSchedulerSwitchTest {

    private final DisasterOpenApiClient openApiClient = mock(DisasterOpenApiClient.class);
    private final Logger schedulerLogger = (Logger) LoggerFactory.getLogger(DisasterFetchScheduler.class);
    private final ListAppender<ILoggingEvent> logAppender = new ListAppender<>();

    @BeforeEach
    void attachLogAppender() {
        logAppender.start();
        schedulerLogger.addAppender(logAppender);
    }

    @AfterEach
    void detachLogAppender() {
        schedulerLogger.detachAppender(logAppender);
    }

    @Test
    @DisplayName("DISASTER_ALERT_FETCH_ENABLED=false 면 공공데이터 API 를 부르지 않고 '수집 꺼짐' warn 을 남긴다")
    void envFalse_skipsOpenApiAndWarns() {
        fetchOnceWithEnv(Map.of("DISASTER_ALERT_FETCH_ENABLED", "false"));

        verify(openApiClient, never()).fetchData();
        assertThat(logAppender.list)
                .filteredOn(event -> event.getLevel() == Level.WARN)
                .singleElement()
                .extracting(ILoggingEvent::getFormattedMessage)
                .asString()
                .contains("수집 꺼짐");
    }

    @Test
    @DisplayName("DISASTER_ALERT_FETCH_ENABLED=true 면 공공데이터 API 를 부른다")
    void envTrue_callsOpenApi() {
        fetchOnceWithEnv(Map.of("DISASTER_ALERT_FETCH_ENABLED", "true"));

        verify(openApiClient, times(1)).fetchData();
    }

    @Test
    @DisplayName("환경변수가 없으면 기본값 true 로 공공데이터 API 를 부른다")
    void envAbsent_callsOpenApi() {
        fetchOnceWithEnv(Map.of());

        verify(openApiClient, times(1)).fetchData();
    }

    /**
     * 이 JVM 에 남은 값이 섞이지 않게 환경변수는 주어진 것으로 바꾸고, 시스템 프로퍼티 사본에서는 스위치 이름을 뺀다.
     * <p>예: 통합 테스트가 남긴 -DDISASTER_ALERT_FETCH_ENABLED=false → 이 컨텍스트에서는 없는 값
     */
    private void isolateFromJvm(MutablePropertySources sources, Map<String, Object> env) {
        sources.replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, env));
        Map<String, Object> systemProperties = new HashMap<>();
        System.getProperties().stringPropertyNames()
                .forEach(name -> systemProperties.put(name, System.getProperty(name)));
        systemProperties.remove("DISASTER_ALERT_FETCH_ENABLED");
        sources.replace(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME,
                new MapPropertySource(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME, systemProperties));
    }

    /**
     * 주어진 환경변수만 있는 상태로 실제 application.yml 을 읽어 스케줄러를 만들고 수집을 한 번 실행한다.
     * <p>예: {DISASTER_ALERT_FETCH_ENABLED=false} → disaster-alert.fetch.enabled=false 로 만든 스케줄러가 1회 실행
     */
    private void fetchOnceWithEnv(Map<String, Object> env) {
        new ApplicationContextRunner()
                .withInitializer(context -> isolateFromJvm(context.getEnvironment().getPropertySources(), env))
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withBean(DisasterFetchScheduler.class, () -> new DisasterFetchScheduler(openApiClient,
                        mock(DisasterAlertService.class), mock(TranslationService.class),
                        mock(AlertNotificationService.class), mock(AlertKindService.class),
                        mock(EventClusteringService.class)))
                .run(context -> context.getBean(DisasterFetchScheduler.class).fetchAndSaveDisasterAlerts());
    }
}
