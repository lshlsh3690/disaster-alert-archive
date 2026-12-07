package com.disaster.alert.alertapi.domain.auth.service;

import com.disaster.alert.alertapi.domain.auth.model.TokenHash;
import com.disaster.alert.alertapi.domain.auth.repository.RefreshTokenRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;

/** 이메일당 하나의 Refresh Token을 Postgres에 저장·확인·삭제한다. 토큰은 해시로만 저장한다. */
@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;

    /**
     * 이 이메일의 Refresh Token을 새 토큰으로 바꾼다(없으면 만든다).
     * <p>예: save("a@x.com", 토큰, 7일) → a@x.com 의 이전 토큰은 더 이상 통하지 않는다
     */
    @Transactional
    public void save(String email, String refreshToken, Duration ttl) {
        refreshTokenRepository.upsert(email, TokenHash.of(refreshToken), LocalDateTime.now().plus(ttl));
    }

    /** 저장된 토큰과 같고 아직 만료 전이면 true. 로그아웃했거나 다른 토큰으로 바뀌었으면 false. */
    @Transactional(readOnly = true)
    public boolean matches(String email, String refreshToken) {
        return refreshTokenRepository.existsValid(email, TokenHash.of(refreshToken), LocalDateTime.now());
    }

    @Transactional
    public void delete(String email) {
        refreshTokenRepository.deleteByEmail(email);
    }

    @Transactional
    public int deleteExpired() {
        return refreshTokenRepository.deleteExpired(LocalDateTime.now());
    }
}
