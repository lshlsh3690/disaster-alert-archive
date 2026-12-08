package com.disaster.alert.alertapi.domain.auth.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * 이메일 인증 코드(3분)와 인증을 마쳤다는 표시(30분)를 JVM 메모리에 둔다.
 *
 * <p>재시작하면 대기 중이던 코드가 사라지지만 사용자가 코드를 다시 받으면 된다.
 * 백엔드를 여러 대로 늘리면 인스턴스마다 따로 쌓이므로 그때는 공유 저장소가 필요하다.
 */
@Component
public class EmailVerificationCodeStore {

    static final Duration TTL = Duration.ofMinutes(3);

    /** 코드를 맞힌 뒤 나머지 가입 양식을 채울 시간. */
    static final Duration VERIFIED_TTL = Duration.ofMinutes(30);

    /** 인증 메일 발송은 로그인 없이 호출돼서 상한이 없으면 힙이 계속 늘 수 있다. */
    private static final long MAX_ENTRIES = 10_000;

    private final Cache<String, String> codes;
    private final Cache<String, Boolean> verified;

    public EmailVerificationCodeStore() {
        this(Ticker.systemTicker());
    }

    EmailVerificationCodeStore(Ticker ticker) {
        this.codes = Caffeine.newBuilder()
                .ticker(ticker)
                .expireAfterWrite(TTL)
                .maximumSize(MAX_ENTRIES)
                .build();
        this.verified = Caffeine.newBuilder()
                .ticker(ticker)
                .expireAfterWrite(VERIFIED_TTL)
                .maximumSize(MAX_ENTRIES)
                .build();
    }

    /**
     * 이 이메일의 인증 코드를 저장한다. 이미 있으면 새 코드로 바꾸고 3분을 다시 센다.
     * <p>예: save("a@x.com", "123456") → 3분 안에 find("a@x.com") 은 "123456"
     */
    public void save(String email, String code) {
        codes.put(email, code);
    }

    public Optional<String> find(String email) {
        return Optional.ofNullable(codes.getIfPresent(email));
    }

    public void markVerified(String email) {
        verified.put(email.trim(), true);
    }

    public boolean isVerified(String email) {
        return verified.getIfPresent(email.trim()) != null;
    }

    /** 가입에 쓴 인증 표시를 지운다. */
    public void clearVerified(String email) {
        verified.invalidate(email.trim());
    }
}
