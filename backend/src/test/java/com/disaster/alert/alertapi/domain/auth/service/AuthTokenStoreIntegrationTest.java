package com.disaster.alert.alertapi.domain.auth.service;

import com.disaster.alert.alertapi.global.testsupport.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** Refresh Token·블랙리스트의 Postgres 저장 동작. 각 테스트는 롤백된다. */
@IntegrationTest
@Transactional
class AuthTokenStoreIntegrationTest {

    private static final String EMAIL = "token-store-test@example.com";

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private TokenBlacklistService tokenBlacklistService;

    @Test
    void 저장한_토큰만_맞고_새로_저장하면_이전_토큰은_틀린다() {
        refreshTokenService.save(EMAIL, "first", Duration.ofDays(7));
        assertThat(refreshTokenService.matches(EMAIL, "first")).isTrue();

        refreshTokenService.save(EMAIL, "second", Duration.ofDays(7));

        assertThat(refreshTokenService.matches(EMAIL, "first")).isFalse();
        assertThat(refreshTokenService.matches(EMAIL, "second")).isTrue();
    }

    @Test
    void 삭제하거나_만료된_토큰은_틀린다() {
        refreshTokenService.save(EMAIL, "deleted", Duration.ofDays(7));
        refreshTokenService.delete(EMAIL);
        assertThat(refreshTokenService.matches(EMAIL, "deleted")).isFalse();

        refreshTokenService.save(EMAIL, "expired", Duration.ofSeconds(-1));
        assertThat(refreshTokenService.matches(EMAIL, "expired")).isFalse();
        assertThat(refreshTokenService.deleteExpired()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void 블랙리스트는_두번_넣어도_되고_만료되면_풀린다() {
        tokenBlacklistService.add("logged-out", Duration.ofDays(1));
        tokenBlacklistService.add("logged-out", Duration.ofDays(1));
        tokenBlacklistService.add("old", Duration.ofSeconds(-1));

        assertThat(tokenBlacklistService.isBlacklisted("logged-out")).isTrue();
        assertThat(tokenBlacklistService.isBlacklisted("never-added")).isFalse();
        assertThat(tokenBlacklistService.isBlacklisted("old")).isFalse();
        assertThat(tokenBlacklistService.deleteExpired()).isGreaterThanOrEqualTo(1);
    }
}
