package com.disaster.alert.alertapi.global.config;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.model.SimpleApiKey;
import org.springframework.ai.model.openai.autoconfigure.OpenAIAutoConfigurationUtil;
import org.springframework.ai.model.openai.autoconfigure.OpenAiConnectionProperties;
import org.springframework.ai.model.openai.autoconfigure.OpenAiEmbeddingProperties;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.backoff.ExponentialBackOffPolicy;
import org.springframework.retry.backoff.Sleeper;
import org.springframework.retry.backoff.ThreadWaitSleeper;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.ResponseErrorHandler;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * 임베딩 서버(llama.cpp) 클라이언트에만 요청 시간 제한을 걸어 만든다(채팅 클라이언트는 그대로).
 * <p>예: embedding.read-timeout=60s, llama.cpp 가 응답 없이 멈춤 → 60초 뒤 ResourceAccessException, 그 알림만 미배정
 *
 * <p>Spring AI 1.0.0 에는 임베딩만의 시간 제한 설정이 없고, {@code spring.http.client.*} 는 채팅 요청까지 바꾼다.
 * 그래서 자동 설정의 {@code OpenAiEmbeddingModel} 빈(없을 때만 만드는 빈)을 이 빈으로 대신한다.
 * 주소·키·모델 옵션은 자동 설정과 같은 {@code spring.ai.openai.embedding.*} 를 같은 규칙으로 읽는다.
 */
@Configuration
public class EmbeddingClientConfig {

    /**
     * 자동 설정과 같은 오류 처리로 임베딩 모델을 만들고, HTTP 요청에 연결·읽기 시간 제한과 짧은 재시도를 둔다.
     * <p>예: embedding.base-url=http://llama:8080 → POST http://llama:8080/v1/embeddings, Authorization: Bearer none
     */
    @Bean
    public OpenAiEmbeddingModel openAiEmbeddingModel(OpenAiConnectionProperties commonProperties,
                                                     OpenAiEmbeddingProperties embeddingProperties,
                                                     RestClient.Builder restClientBuilder,
                                                     ClientHttpRequestFactoryBuilder<?> requestFactoryBuilder,
                                                     ClientHttpRequestFactorySettings requestFactorySettings,
                                                     ResponseErrorHandler responseErrorHandler,
                                                     ObjectProvider<ObservationRegistry> observationRegistry,
                                                     @Value("${embedding.connect-timeout}") Duration connectTimeout,
                                                     @Value("${embedding.read-timeout}") Duration readTimeout) {
        var connection = OpenAIAutoConfigurationUtil.resolveConnectionProperties(
                commonProperties, embeddingProperties, "embedding");                  // embedding 값이 있으면 그것, 없으면 공통 값
        var timeouts = requestFactorySettings                                         // spring.http.client.* 값에 시간만 덮어쓴다
                .withConnectTimeout(connectTimeout)
                .withReadTimeout(readTimeout);
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(connection.baseUrl())
                .apiKey(new SimpleApiKey(connection.apiKey()))
                .headers(connection.headers())
                .embeddingsPath(embeddingProperties.getEmbeddingsPath())
                .restClientBuilder(restClientBuilder                                  // 빈이 프로토타입이라 채팅 클라이언트와 따로다
                        .requestFactory(requestFactoryBuilder.build(timeouts)))
                .responseErrorHandler(responseErrorHandler)
                .build();
        return new OpenAiEmbeddingModel(api, embeddingProperties.getMetadataMode(), embeddingProperties.getOptions(),
                embeddingRetryTemplate(new ThreadWaitSleeper()), observationRegistry.getIfUnique(() -> ObservationRegistry.NOOP));
    }

    /**
     * 임베딩 서버의 5xx 만 짧게 다시 시도한다(2초·4초·8초 뒤, 모두 4번).
     * <p>예: llama.cpp 가 모델을 읽는 6~13초 동안 503 → 다시 시도해 성공, 계속 500 → 14초 기다린 뒤 실패
     *
     * <p>Spring AI 공용 재시도(10번, 대기 합계 약 19분)를 쓰면 수집 루프 안의 알림 1건이 뒤 알림들의 푸시까지 막는다.
     */
    static RetryTemplate embeddingRetryTemplate(Sleeper sleeper) {
        var backOff = new ExponentialBackOffPolicy();
        backOff.setInitialInterval(2_000);
        backOff.setMultiplier(2);
        backOff.setMaxInterval(8_000);
        backOff.setSleeper(sleeper);
        return RetryTemplate.builder()
                .maxAttempts(4)
                .retryOn(TransientAiException.class)                                  // 4xx·시간 초과·연결 실패는 제외
                .customBackoff(backOff)
                .build();
    }
}
