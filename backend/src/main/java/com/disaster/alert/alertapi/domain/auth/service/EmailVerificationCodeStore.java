package com.disaster.alert.alertapi.domain.auth.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 이메일 인증 코드(3분)와 인증을 마친 요청자에게 준 증명값(30분)을 JVM 메모리에 둔다.
 *
 * <p>재시작하면 대기 중이던 코드가 사라지지만 사용자가 코드를 다시 받으면 된다.
 * 백엔드를 여러 대로 늘리면 인스턴스마다 따로 쌓이므로 그때는 공유 저장소가 필요하다.
 */
@Component
public class EmailVerificationCodeStore {

    static final Duration TTL = Duration.ofMinutes(3);

    /** 코드를 맞힌 뒤 나머지 가입 양식을 채울 시간. */
    public static final Duration VERIFIED_TTL = Duration.ofMinutes(30);

    /** 인증 메일 발송은 로그인 없이 호출돼서 상한이 없으면 힙이 계속 늘 수 있다. */
    private static final long MAX_ENTRIES = 10_000;

    /** 6자리 코드를 차례로 대입하지 못하게 코드 하나당 확인 횟수를 제한한다. */
    private static final int MAX_ATTEMPTS = 5;

    private record IssuedCode(String code, AtomicInteger attempts) {
    }

    private final Cache<String, IssuedCode> codes;
    private final Cache<String, String> verified; // 이메일 → 증명값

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
     * 이 이메일의 인증 코드를 저장한다. 이미 있으면 새 코드로 바꾸고 3분과 확인 횟수를 다시 센다.
     * <p>예: save("a@x.com", "123456") → 3분 안에 consume("a@x.com", "123456") 은 true
     */
    public void save(String email, String code) {
        codes.put(email, new IssuedCode(code, new AtomicInteger()));
    }

    /**
     * 코드가 맞으면 지우고 true. 맞든 틀리든 5번까지만 확인한다.
     * <p>예: 5번 틀린 뒤 맞는 코드 → false, 맞힌 코드를 다시 → false
     */
    public boolean consume(String email, String code) {
        IssuedCode issued = codes.getIfPresent(email);
        if (issued == null || issued.attempts().incrementAndGet() > MAX_ATTEMPTS || !issued.code().equals(code)) {
            return false;
        }
        return codes.asMap().remove(email, issued); // 동시에 맞혀도 한 번만 성공한다
    }

    /**
     * 이메일 인증을 마쳤음을 기록하고, 인증한 요청자만 갖는 증명값을 돌려준다.
     * <p>예: p = markVerified("a@x.com") → isVerified("a@x.com", p) 는 true, 다른 값은 false
     */
    public String markVerified(String email) {
        String proof = UUID.randomUUID().toString();
        verified.put(email.trim(), proof);
        return proof;
    }

    public boolean isVerified(String email, String proof) {
        return proof != null && proof.equals(verified.getIfPresent(email.trim()));
    }

    /** 가입에 쓴 증명값을 지운다. */
    public void clearVerified(String email) {
        verified.invalidate(email.trim());
    }
}
