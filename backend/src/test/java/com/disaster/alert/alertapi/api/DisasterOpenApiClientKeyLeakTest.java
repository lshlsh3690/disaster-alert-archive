package com.disaster.alert.alertapi.api;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.YamlMapFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 재난문자 API 서비스 키는 호출 URL 에 실리므로, 어떤 실패에서도 로그(메시지·stack trace)에 남으면 안 된다.
 * <p>로그 레벨은 application.yml 의 logging.level 을 그대로 적용한다.
 */
class DisasterOpenApiClientKeyLeakTest {

    private static final String KEY = "SECRETSERVICEKEY123";

    private final LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
    private final Map<Logger, Level> previousLevels = new HashMap<>();
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private HttpServer server;

    @BeforeEach
    void setUp() {
        setLevel(org.slf4j.Logger.ROOT_LOGGER_NAME, Level.INFO);
        applicationYmlLevels().forEach((name, level) -> setLevel(name, Level.toLevel(level)));
        appender.start();
        context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME).detachAppender(appender);
        previousLevels.forEach(Logger::setLevel);
        if (server != null) server.stop(0);
    }

    @Test
    @DisplayName("연결에 실패해도 키가 로그에 남지 않는다")
    void connectionRefused() throws IOException {
        DisasterOpenApiClient client = clientTo(closedPort());

        assertThat(callAll(client)).containsOnlyNulls();

        assertNoKeyInLogs();
    }

    @Test
    @DisplayName("API 가 요청 주소를 되돌려주는 401 을 응답해도 키가 로그에 남지 않는다")
    void errorResponseEchoingRequest() throws IOException {
        DisasterOpenApiClient client = clientTo(startServer(401, uri -> "invalid request: " + uri));

        assertThat(callAll(client)).containsOnlyNulls();

        assertNoKeyInLogs();
        assertThat(logs()).contains("401");
    }

    @Test
    @DisplayName("예외 메시지에 URL 이 들어 있어도 키가 로그에 남지 않는다")
    void exceptionMessageWithUrl() {
        DisasterOpenApiClient client = client((uri, method) -> {
            throw new IOException("failed: " + uri);
        });

        assertThat(callAll(client)).containsOnlyNulls();

        assertNoKeyInLogs();
        assertThat(logs()).contains("IOException");
    }

    @Test
    @DisplayName("호출에 성공해도 키가 로그에 남지 않는다")
    void success() throws IOException {
        DisasterOpenApiClient client = clientTo(startServer(200, uri -> "{}"));

        assertThat(callAll(client)).containsOnly("{}");

        assertNoKeyInLogs();
    }

    private static java.util.ArrayList<String> callAll(DisasterOpenApiClient client) {
        java.util.ArrayList<String> results = new java.util.ArrayList<>();
        results.add(client.fetchData());
        results.add(client.fetchData("20261226", 1, 10));
        results.add(client.fetchData(1, 10));
        return results;
    }

    private void assertNoKeyInLogs() {
        assertThat(appender.list).isNotEmpty();
        assertThat(logs()).doesNotContain(KEY);
    }

    private String logs() {
        return List.copyOf(appender.list).stream()
                .map(event -> event.getFormattedMessage()
                        + (event.getThrowableProxy() == null ? "" : ThrowableProxyUtil.asString(event.getThrowableProxy())))
                .collect(Collectors.joining("\n"));
    }

    // 운영과 같은 HttpComponents 팩토리를 쓰고 접속 대상만 로컬 포트로 바꾼다
    private static DisasterOpenApiClient clientTo(int port) {
        HttpComponentsClientHttpRequestFactory delegate = new HttpComponentsClientHttpRequestFactory();
        return client((uri, method) -> delegate.createRequest(
                URI.create("http://127.0.0.1:" + port + uri.getRawPath() + "?" + uri.getRawQuery()), method));
    }

    private static DisasterOpenApiClient client(ClientHttpRequestFactory factory) {
        DisasterOpenApiClient client = new DisasterOpenApiClient(new RestTemplate(factory));
        ReflectionTestUtils.setField(client, "serviceKey", KEY);
        return client;
    }

    private int startServer(int status, Function<String, String> body) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            byte[] bytes = body.apply(exchange.getRequestURI().toString()).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        return server.getAddress().getPort();
    }

    private static int closedPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> applicationYmlLevels() {
        YamlMapFactoryBean yaml = new YamlMapFactoryBean();
        yaml.setResources(new ClassPathResource("application.yml"));
        // 첫 문서의 logging.level 만 쓴다 (뒤 문서는 도구 프로필의 server.port)
        Map<String, Object> logging = (Map<String, Object>) yaml.getObject().get("logging");
        return (Map<String, String>) logging.get("level");
    }

    private void setLevel(String name, Level level) {
        Logger logger = context.getLogger(name);
        previousLevels.putIfAbsent(logger, logger.getLevel());
        logger.setLevel(level);
    }
}
