package com.disaster.alert.alertapi.domain.auth.service;

import com.disaster.alert.alertapi.global.testsupport.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** Refresh Token 의 Postgres 저장 동작. 각 테스트는 롤백된다. */
@IntegrationTest
@Transactional
class AuthTokenStoreIntegrationTest {

    private static final String EMAIL = "token-store-test@example.com";

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Test
    void 저장된_토큰일_때만_교체되고_이전_토큰은_다시_못_쓴다() {
        refreshTokenService.save(EMAIL, "first", Duration.ofDays(7));

        assertThat(refreshTokenService.rotate(EMAIL, "first", "second", Duration.ofDays(7))).isTrue();

        assertThat(refreshTokenService.rotate(EMAIL, "first", "third", Duration.ofDays(7))).isFalse();
        assertThat(refreshTokenService.rotate(EMAIL, "second", "third", Duration.ofDays(7))).isTrue();
    }

    @Test
    void 삭제하거나_만료된_토큰은_교체되지_않는다() {
        refreshTokenService.save(EMAIL, "deleted", Duration.ofDays(7));
        refreshTokenService.delete(EMAIL);
        assertThat(refreshTokenService.rotate(EMAIL, "deleted", "next", Duration.ofDays(7))).isFalse();

        refreshTokenService.save(EMAIL, "expired", Duration.ofSeconds(-1));
        assertThat(refreshTokenService.rotate(EMAIL, "expired", "next", Duration.ofDays(7))).isFalse();
        assertThat(refreshTokenService.deleteExpired()).isGreaterThanOrEqualTo(1);
    }
}
