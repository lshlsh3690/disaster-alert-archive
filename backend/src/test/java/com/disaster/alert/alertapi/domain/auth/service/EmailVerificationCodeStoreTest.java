package com.disaster.alert.alertapi.domain.auth.service;

import com.github.benmanes.caffeine.cache.Ticker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class EmailVerificationCodeStoreTest {

    private final AtomicLong nanos = new AtomicLong();
    private EmailVerificationCodeStore store;

    @BeforeEach
    void setUp() {
        Ticker fakeTicker = nanos::get;
        store = new EmailVerificationCodeStore(fakeTicker);
    }

    @Test
    void 저장한_코드를_맞히면_통과한다() {
        store.save("a@example.com", "123456");

        assertThat(store.consume("a@example.com", "123456")).isTrue();
    }

    @Test
    void 저장하지_않은_이메일은_통과하지_않는다() {
        assertThat(store.consume("none@example.com", "123456")).isFalse();
    }

    @Test
    void 같은_이메일에_다시_저장하면_새_코드만_통과한다() {
        store.save("a@example.com", "111111");
        store.save("a@example.com", "222222");

        assertThat(store.consume("a@example.com", "111111")).isFalse();
        assertThat(store.consume("a@example.com", "222222")).isTrue();
    }

    @Test
    void 삼분이_지나면_코드가_사라지고_틀려도_시간이_늘지_않는다() {
        store.save("a@example.com", "123456");

        nanos.addAndGet(Duration.ofMinutes(2).toNanos());
        assertThat(store.consume("a@example.com", "000000")).isFalse();
        nanos.addAndGet(Duration.ofSeconds(61).toNanos());

        assertThat(store.consume("a@example.com", "123456")).isFalse();
    }

    @Test
    void 인증_표시는_삼십분이_지나면_사라진다() {
        String proof = store.markVerified("a@example.com");

        nanos.addAndGet(Duration.ofMinutes(29).toNanos());
        assertThat(store.isVerified("a@example.com", proof)).isTrue();

        nanos.addAndGet(Duration.ofMinutes(2).toNanos());
        assertThat(store.isVerified("a@example.com", proof)).isFalse();
    }
}
