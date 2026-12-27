package com.disaster.alert.alertapi.domain.news.config;

import com.disaster.alert.alertapi.domain.news.service.NewsKeywordExtractor;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.observation.ObservationRegistry;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.springframework.ai.model.SimpleApiKey;
import org.springframework.ai.model.openai.autoconfigure.OpenAIAutoConfigurationUtil;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatProperties;
import org.springframework.ai.model.openai.autoconfigure.OpenAiConnectionProperties;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.support.RetryTemplate;
import org.springframework.web.client.ResponseErrorHandler;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * 뉴스 핵심어 추출에만 요청 시간 제한을 건 OpenAI 채팅 클라이언트를 만든다(다른 채팅 호출은 그대로).
 * <p>예 : news.keyword-read-timeout=10s, OpenAI 가 응답하지 않음 -> 10초 뒤 추출 실패로 기록
 *
 * <p>추출은 기사 조회 요청 안에서 동기로 돈다. Spring AI 공용 재시도를 쓰면 대기 시간이 제한을 몇 배로 넘기므로
 * 한 번만 부른다. 실패한 사건은 {@code news.refresh-hours} 뒤에 다시 시도한다.
 * {@code ChatModel} 을 빈으로 등록하지 않는다. 등록하면 자동 설정의 공용 채팅 모델이 만들어지지 않는다.
 */
@Configuration
public class NewsKeywordClientConfig {

    /**
     * 자동 설정과 같은 {@code spring.ai.openai.*} 를 읽어 전용 채팅 모델을 만들고 추출기에 넣는다.
     * <p>예 : base-url=https://api.openai.com -> POST https://api.openai.com/v1/chat/completions
     */
    @Bean
    public NewsKeywordExtractor newsKeywordExtractor(OpenAiConnectionProperties commonProperties,
                                                     OpenAiChatProperties chatProperties,
                                                     RestClient.Builder restClientBuilder,
                                                     ClientHttpRequestFactorySettings requestFactorySettings,
                                                     ResponseErrorHandler responseErrorHandler,
                                                     ObjectProvider<ObservationRegistry> observationRegistry,
                                                     ObjectMapper objectMapper,
                                                     @Value("${news.keyword-connect-timeout}") Duration connectTimeout,
                                                     @Value("${news.keyword-read-timeout}") Duration readTimeout) {
        var connection = OpenAIAutoConfigurationUtil.resolveConnectionProperties(
                commonProperties, chatProperties, "chat");                            // chat 값이 있으면 그것, 없으면 공통 값
        var timeouts = requestFactorySettings                                         // spring.http.client.* 값에 시간만 덮어쓴다
                .withConnectTimeout(connectTimeout)
                .withReadTimeout(readTimeout);
        OpenAiApi api = OpenAiApi.builder()
                .baseUrl(connection.baseUrl())
                .apiKey(new SimpleApiKey(connection.apiKey()))
                .headers(connection.headers())
                .completionsPath(chatProperties.getCompletionsPath())
                .restClientBuilder(restClientBuilder                                  // 빈이 프로토타입이라 공용 클라이언트와 따로다
                        .requestFactory(ClientHttpRequestFactoryBuilder.httpComponents()
                                // Apache 기본값은 429·503 을 Retry-After 만큼 잔 뒤 다시 보낸다. 그 대기는 읽기 제한에 걸리지 않는다
                                .withHttpClientCustomizer(HttpClientBuilder::disableAutomaticRetries)
                                .build(timeouts)))
                .responseErrorHandler(responseErrorHandler)
                .build();
        OpenAiChatModel chatModel = OpenAiChatModel.builder()
                .openAiApi(api)
                .defaultOptions(chatProperties.getOptions())
                .retryTemplate(RetryTemplate.builder().maxAttempts(1).build())
                .observationRegistry(observationRegistry.getIfUnique(() -> ObservationRegistry.NOOP))
                .build();
        return new NewsKeywordExtractor(chatModel, objectMapper);
    }
}
