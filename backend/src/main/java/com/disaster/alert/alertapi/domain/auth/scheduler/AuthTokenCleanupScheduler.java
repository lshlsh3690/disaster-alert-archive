package com.disaster.alert.alertapi.domain.auth.scheduler;

import com.disaster.alert.alertapi.domain.auth.service.RefreshTokenService;
import com.disaster.alert.alertapi.domain.auth.service.TokenBlacklistService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 만료된 Refresh Token·블랙리스트 행을 하루 한 번 지운다. 만료된 행은 조회에서 이미 무시되어 지우는 시점은 중요하지 않다. */
@Component
@RequiredArgsConstructor
@Slf4j
public class AuthTokenCleanupScheduler {

    private final RefreshTokenService refreshTokenService;
    private final TokenBlacklistService tokenBlacklistService;

    @Scheduled(cron = "0 20 4 * * *")
    public void deleteExpiredTokens() {
        int refreshTokens = refreshTokenService.deleteExpired();
        int blacklisted = tokenBlacklistService.deleteExpired();
        log.info("만료된 인증 토큰 정리: refresh_token {}건, token_blacklist {}건", refreshTokens, blacklisted);
    }
}
