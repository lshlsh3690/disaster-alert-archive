package com.disaster.alert.alertapi.domain.auth.service;

import com.disaster.alert.alertapi.domain.auth.model.TokenHash;
import com.disaster.alert.alertapi.domain.auth.repository.BlacklistedTokenRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;

/** 로그아웃·재발급으로 폐기한 토큰을 토큰 자체의 남은 수명 동안 Postgres에 기억한다. 토큰은 해시로만 저장한다. */
@Service
@RequiredArgsConstructor
public class TokenBlacklistService {

    private final BlacklistedTokenRepository blacklistedTokenRepository;

    /**
     * 토큰을 남은 수명 동안 막는다. 이미 막은 토큰을 다시 넣어도 오류가 나지 않는다.
     * <p>예: add(토큰, 남은 3일) → 3일 동안 isBlacklisted(토큰) 이 true
     */
    @Transactional
    public void add(String token, Duration remaining) {
        blacklistedTokenRepository.insertIfAbsent(TokenHash.of(token), LocalDateTime.now().plus(remaining));
    }

    @Transactional(readOnly = true)
    public boolean isBlacklisted(String token) {
        return blacklistedTokenRepository.existsByTokenHashAndExpiresAtAfter(TokenHash.of(token), LocalDateTime.now());
    }

    @Transactional
    public int deleteExpired() {
        return blacklistedTokenRepository.deleteExpired(LocalDateTime.now());
    }
}
