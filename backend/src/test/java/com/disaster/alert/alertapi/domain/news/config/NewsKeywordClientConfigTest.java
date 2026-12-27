package com.disaster.alert.alertapi.domain.news.config;

import com.disaster.alert.alertapi.domain.news.service.NewsKeywordExtractor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatProperties;
import org.springframework.ai.model.openai.autoconfigure.OpenAiConnectionProperties;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.ai.retry.RetryUtils;
import org.springframework.ai.retry.autoconfigure.SpringAiRetryAutoConfiguration;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.http.client.HttpClientAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class NewsKeywordClientConfigTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final CountDownLatch release = new CountDownLatch(1);
    private final ExecutorService executor = Executors.newCachedThreadPool();
    private volatile boolean hang;
    private volatile boolean rateLimited;
    private HttpServer server;

    @BeforeEach
    void startFakeOpenAi() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(executor);
        server.createContext("/v1/chat/completions", exchange -> {
            calls.incrementAndGet();
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            if (hang) {
                try {
                    release.await(30, TimeUnit.SECONDS); // 응답 없이 붙잡는다
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (rateLimited) {
                exchange.getResponseHeaders().add("Retry-After", "1");
                exchange.sendResponseHeaders(429, -1);
                exchange.close();
                return;
            }
            byte[] body = """
                    {"id":"x","object":"chat.completion","created":0,"model":"gpt-6-luna",
                     "choices":[{"index":0,"finish_reason":"stop",
                       "message":{"role":"assistant","content":"{\\"keywords\\": [\\"낙석\\"]}"}}]}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopFakeOpenAi() {
        release.countDown();
        server.stop(0);
        executor.shutdownNow();
    }

    private NewsKeywordExtractor extractor(Duration readTimeout) {
        var connection = new OpenAiConnectionProperties();
        connection.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
        connection.setApiKey("test");
        return new NewsKeywordClientConfig().newsKeywordExtractor(connection, new OpenAiChatProperties(),
                RestClient.builder(),
                ClientHttpRequestFactorySettings.defaults(), RetryUtils.DEFAULT_RESPONSE_ERROR_HANDLER,
                new StaticListableBeanFactory().getBeanProvider(io.micrometer.observation.ObservationRegistry.class),
                objectMapper, Duration.ofSeconds(2), readTimeout);
    }

    @Test
    @DisplayName("핵심어 요청은 gpt-6-luna 를 추론 없이 max_completion_tokens 로 부른다")
    void sendsLunaRequest() throws IOException {
        // 응답 {"keywords": ["낙석"]} -> [낙석]
        assertThat(extractor(Duration.ofSeconds(5)).extract(List.of("국도 낙석 발생, 우회 바랍니다"), List.of()))
                .contains(List.of("낙석"));

        JsonNode request = objectMapper.readTree(requestBody.get());
        assertThat(request.path("model").asText()).isEqualTo("gpt-6-luna");
        assertThat(request.path("reasoning_effort").asText()).isEqualTo("none");
        assertThat(request.path("max_completion_tokens").asInt()).isEqualTo(60);
        assertThat(request.has("max_tokens")).isFalse(); // 새 모델은 max_tokens 를 거절한다
        assertThat(request.path("response_format").path("type").asText()).isEqualTo("json_object");
    }

    @Test
    @DisplayName("응답이 읽기 시간 제한을 넘기면 다시 부르지 않고 추출 실패로 돌려준다")
    void timeoutBecomesExtractionFailure() {
        hang = true;
        long started = System.nanoTime();

        assertThat(extractor(Duration.ofMillis(300)).extract(List.of("국도 낙석 발생"), List.of())).isEmpty();

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(10));
        assertThat(calls).hasValue(1);
    }

    @Test
    @DisplayName("429 를 받으면 HTTP 클라이언트도 다시 보내지 않고 추출 실패로 돌려준다")
    void rateLimitIsNotRetried() {
        rateLimited = true;

        assertThat(extractor(Duration.ofSeconds(5)).extract(List.of("국도 낙석 발생"), List.of())).isEmpty();

        assertThat(calls).hasValue(1);
    }

    @Test
    @DisplayName("자동 설정과 함께 띄우면 추출기 빈이 생기고 공용 ChatModel 은 하나 그대로다")
    void keepsSharedChatModel() {
        new ApplicationContextRunner()
                // Duration 변환 : 실제 앱에서는 SpringApplication 이 넣어 준다
                .withInitializer(context -> context.getBeanFactory()
                        .setConversionService(ApplicationConversionService.getSharedInstance()))
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class, HttpClientAutoConfiguration.class,
                        RestClientAutoConfiguration.class, SpringAiRetryAutoConfiguration.class,
                        ToolCallingAutoConfiguration.class, OpenAiChatAutoConfiguration.class))
                .withUserConfiguration(NewsKeywordClientConfig.class)
                .withPropertyValues("spring.ai.openai.api-key=test",
                        "news.keyword-connect-timeout=5s", "news.keyword-read-timeout=10s")
                .run(context -> assertThat(context)
                        .hasNotFailed()
                        .hasSingleBean(NewsKeywordExtractor.class)
                        .hasSingleBean(ChatModel.class));
    }
}

