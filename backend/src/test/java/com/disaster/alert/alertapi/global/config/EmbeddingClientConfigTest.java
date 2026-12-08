package com.disaster.alert.alertapi.global.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.retry.support.RetryTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmbeddingClientConfigTest {

    private final List<Long> waits = new ArrayList<>();
    private final RetryTemplate retry = EmbeddingClientConfig.embeddingRetryTemplate(waits::add);   // 실제로 기다리지 않는다
    private final AtomicInteger calls = new AtomicInteger();

    @Test
    @DisplayName("5xx 가 계속되면 4번 시도하고 합계 14초만 기다린다")
    void serverErrorIsRetriedBriefly() {
        assertThatThrownBy(() -> retry.execute(context -> {
            calls.incrementAndGet();
            throw new TransientAiException("500");
        })).isInstanceOf(TransientAiException.class);

        assertThat(calls).hasValue(4);
        assertThat(waits).containsExactly(2_000L, 4_000L, 8_000L);
    }

    @Test
    @DisplayName("4xx 는 다시 시도하지 않는다")
    void clientErrorIsNotRetried() {
        assertThatThrownBy(() -> retry.execute(context -> {
            calls.incrementAndGet();
            throw new NonTransientAiException("400");
        })).isInstanceOf(NonTransientAiException.class);

        assertThat(calls).hasValue(1);
        assertThat(waits).isEmpty();
    }
}
