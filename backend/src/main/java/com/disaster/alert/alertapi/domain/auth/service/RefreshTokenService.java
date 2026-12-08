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

    /**
     * 저장된 토큰이 current 이고 만료 전일 때만 next 로 바꾼다. 같은 current 로 동시에 불러도 한 번만 true 다.
     * <p>예: rotate(email, A, B) → true, 이어서 rotate(email, A, C) → false
     */
    @Transactional
    public boolean rotate(String email, String current, String next, Duration ttl) {
        LocalDateTime now = LocalDateTime.now();
        return refreshTokenRepository.replace(email, TokenHash.of(current), TokenHash.of(next), now.plus(ttl), now) == 1;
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
