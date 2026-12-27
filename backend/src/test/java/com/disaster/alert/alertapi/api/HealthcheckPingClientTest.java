package com.disaster.alert.alertapi.api;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class HealthcheckPingClientTest {

    // SECRET_PATH : ping URL 에서 남에게 알려지면 안 되는 부분
    private static final String SECRET_PATH = "/secret-uuid";

    private final Logger rootLogger = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    private final Logger clientLogger = (Logger) LoggerFactory.getLogger(HealthcheckPingClient.class);
    private final ListAppender<ILoggingEvent> logs = new ListAppender<>();
    private final BlockingQueue<String> requests = new LinkedBlockingQueue<>();
    private final CountDownLatch responded = new CountDownLatch(1);
    private Level originalLevel;
    private HttpServer server;

    @BeforeEach
    void captureLogs() {
        originalLevel = clientLogger.getLevel();
        clientLogger.setLevel(Level.ALL);
        logs.list = new CopyOnWriteArrayList<>();
        logs.start();
        rootLogger.addAppender(logs);
    }

    @AfterEach
    void cleanUp() {
        rootLogger.detachAppender(logs);
        clientLogger.setLevel(originalLevel);
        if (server != null) server.stop(0);
    }

    @Test
    @DisplayName("URL 이 있으면 그 주소로 GET 을 한 번 보내고 로그를 남기지 않는다")
    void sendsGetToConfiguredUrl() throws Exception {
        // 호출 : 200 을 주는 서버로 ping 을 보낸다
        new HealthcheckPingClient(startServer(200)).ping();

        // 서버가 받은 요청은 GET 한 번뿐
        assertThat(requests.poll(5, TimeUnit.SECONDS)).isEqualTo("GET " + SECRET_PATH);
        assertThat(requests.poll(300, TimeUnit.MILLISECONDS)).isNull();
        // 1분마다 도는 정상 흐름이라 성공은 기록하지 않는다
        assertThat(clientLogs()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    @DisplayName("URL 이 비었거나 공백이면 아무것도 하지 않는다")
    void blankUrl_isOff(String blankUrl) {
        // 호출 : 꺼진 상태에서 ping 을 부른다
        assertThatCode(() -> new HealthcheckPingClient(blankUrl).ping()).doesNotThrowAnyException();

        // 꺼 둔 것은 오류가 아니므로 warn 도 없다
        assertThat(clientLogs()).isEmpty();
    }

    @Test
    @DisplayName("응답이 늦어도 ping 은 기다리지 않고 돌아온다")
    void doesNotWaitForResponse() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        String url = startServer(200, release);

        // 호출 : 응답을 붙잡고 있는 서버로 ping 을 보낸다
        new HealthcheckPingClient(url).ping();

        // 응답을 풀어 주기 전에 여기까지 왔고 요청은 이미 나갔다
        assertThat(requests.poll(5, TimeUnit.SECONDS)).isEqualTo("GET " + SECRET_PATH);
        assertThat(release.getCount()).isEqualTo(1);
        // 응답을 풀어 주고 다 보낼 때까지 기다린다 (먼저 서버를 닫으면 연결 실패 경고가 다음 테스트에 섞인다)
        release.countDown();
        assertThat(responded.await(5, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    @DisplayName("2xx 가 아닌 응답은 상태 코드만 warn 으로 남긴다")
    void non2xx_logsStatusOnly() throws Exception {
        // 호출 : 없는 체크라고 404 를 주는 서버로 ping 을 보낸다
        new HealthcheckPingClient(startServer(404)).ping();

        ILoggingEvent warning = awaitWarning();
        assertThat(warning.getFormattedMessage()).contains("404");
        assertNoUrlInLogs();
    }

    @Test
    @DisplayName("연결에 실패해도 예외를 던지지 않고 예외 이름만 warn 으로 남긴다")
    void connectionFailure_logsExceptionNameOnly() throws Exception {
        // closedPort : 아무도 듣지 않는 포트
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            closedPort = socket.getLocalPort();
        }
        String url = "http://127.0.0.1:" + closedPort + SECRET_PATH;

        // 호출 : 연결할 수 없는 주소로 ping 을 보낸다
        assertThatCode(() -> new HealthcheckPingClient(url).ping()).doesNotThrowAnyException();

        ILoggingEvent warning = awaitWarning();
        assertThat(warning.getFormattedMessage()).contains("ConnectException");
        assertNoUrlInLogs();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "hc-ping.com/secret-uuid",            // https:// 를 빠뜨림
            "https://hc-ping.com/secret-uuid 1",  // 가운데 공백, URI 예외 메시지에 원문이 들어간다
            "ftp://hc-ping.com/secret-uuid"})     // http 가 아님
    @DisplayName("URL 형식이 잘못돼도 예외를 던지지 않고 예외 이름만 warn 으로 남긴다")
    void malformedUrl_logsExceptionNameOnly(String malformedUrl) throws Exception {
        // 호출 : 잘못 적은 주소로 ping 을 보낸다
        assertThatCode(() -> new HealthcheckPingClient(malformedUrl).ping()).doesNotThrowAnyException();

        ILoggingEvent warning = awaitWarning();
        assertThat(warning.getFormattedMessage()).contains("IllegalArgumentException");
        assertNoUrlInLogs();
    }

    private String startServer(int status) throws Exception {
        return startServer(status, new CountDownLatch(0));
    }

    private String startServer(int status, CountDownLatch release) throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
            try {
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
            responded.countDown();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + SECRET_PATH;
    }

    private List<ILoggingEvent> clientLogs() {
        return logs.list.stream()
                .filter(event -> event.getLoggerName().equals(HealthcheckPingClient.class.getName()))
                .toList();
    }

    private ILoggingEvent awaitWarning() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (clientLogs().isEmpty() && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertThat(clientLogs()).hasSize(1);
        assertThat(clientLogs().get(0).getLevel()).isEqualTo(Level.WARN);
        return clientLogs().get(0);
    }

    private void assertNoUrlInLogs() {
        // 다른 로거와 스택트레이스까지 포함해 비밀 경로가 한 번도 나오지 않는다
        assertThat(logs.list).allSatisfy(event -> {
            String stackTrace = event.getThrowableProxy() == null ? "" : ThrowableProxyUtil.asString(event.getThrowableProxy());
            assertThat(event.getFormattedMessage() + stackTrace).doesNotContain("secret-uuid");
        });
    }
}
