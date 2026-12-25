package com.disaster.alert.alertapi.api;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletionException;

/**
 * 재난문자 수집이 살아 있다는 신호를 Healthchecks.io 로 보낸다. 신호가 끊기면 Healthchecks.io 가 알림을 보낸다.
 *
 * <p>ping URL 은 아는 사람이면 누구나 신호를 보낼 수 있는 비밀값이라 로그에 남기지 않는다.
 * 예외 메시지와 스택트레이스에도 URL 이 들어갈 수 있어 예외는 클래스 이름만 남긴다.
 * RestTemplate 은 debug 로그에 URL 을 찍어 쓰지 않는다.
 */
@Slf4j
@Component
public class HealthcheckPingClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
    private final String pingUrl;

    public HealthcheckPingClient(@Value("${disaster-alert.healthcheck-ping-url}") String pingUrl) {
        this.pingUrl = pingUrl.trim();
    }

    /**
     * ping URL 로 GET 을 보내고 응답을 기다리지 않는다. 실패해도 예외를 던지지 않고 warn 만 남긴다.
     *
     * <p>pingUrl 있음 -> GET 1회
     * <p>pingUrl 비어 있음 -> 아무것도 하지 않음
     */
    public void ping() {
        if (pingUrl.isEmpty()) return;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(pingUrl)).timeout(REQUEST_TIMEOUT).build();
            // 비동기 전송 : 응답이 늦어도 수집 스레드를 붙잡지 않는다
            httpClient.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                    .whenComplete((response, error) -> {
                        if (error != null) {
                            logFailure(error);
                        } else if (response.statusCode() / 100 != 2) {
                            log.warn("Healthchecks ping 실패: HTTP {}", response.statusCode());
                        }
                    });
        } catch (Exception e) {
            // URL 형식 오류 : 요청을 만들 때 바로 예외가 난다 ("hc-ping.com/..." 처럼 https:// 가 빠짐)
            logFailure(e);
        }
    }

    /**
     * 실패 원인을 예외 클래스 이름으로만 남긴다.
     *
     * <p>error : 전송 중 난 예외 (CompletionException 으로 감싸였으면 안쪽 예외)
     *
     * <p>예 : CompletionException(ConnectException) -> "ConnectException"
     */
    private void logFailure(Throwable error) {
        Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
        log.warn("Healthchecks ping 실패: {}", cause.getClass().getSimpleName());
    }
}
