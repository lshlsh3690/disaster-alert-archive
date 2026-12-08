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
    void 저장한_코드를_이메일로_찾는다() {
        store.save("a@example.com", "123456");

        assertThat(store.find("a@example.com")).contains("123456");
    }

    @Test
    void 저장하지_않은_이메일은_비어_있다() {
        assertThat(store.find("none@example.com")).isEmpty();
    }

    @Test
    void 같은_이메일에_다시_저장하면_새_코드로_바뀐다() {
        store.save("a@example.com", "111111");
        store.save("a@example.com", "222222");

        assertThat(store.find("a@example.com")).contains("222222");
    }

    @Test
    void 삼분이_지나면_코드가_사라진다() {
        store.save("a@example.com", "123456");

        nanos.addAndGet(Duration.ofMinutes(3).minusSeconds(1).toNanos());
        assertThat(store.find("a@example.com")).isPresent();

        nanos.addAndGet(Duration.ofSeconds(2).toNanos());
        assertThat(store.find("a@example.com")).isEmpty();
    }

    @Test
    void 인증_표시는_삼십분이_지나면_사라진다() {
        store.markVerified("a@example.com");

        nanos.addAndGet(Duration.ofMinutes(29).toNanos());
        assertThat(store.isVerified("a@example.com")).isTrue();

        nanos.addAndGet(Duration.ofMinutes(2).toNanos());
        assertThat(store.isVerified("a@example.com")).isFalse();
    }
}
