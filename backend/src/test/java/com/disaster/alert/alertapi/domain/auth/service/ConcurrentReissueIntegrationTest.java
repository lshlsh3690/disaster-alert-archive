package com.disaster.alert.alertapi.domain.auth.service;

import com.disaster.alert.alertapi.domain.member.model.Member;
import com.disaster.alert.alertapi.domain.member.model.MemberRole;
import com.disaster.alert.alertapi.domain.member.repository.MemberRepository;
import com.disaster.alert.alertapi.global.security.jwt.JwtTokenProvider;
import com.disaster.alert.alertapi.global.testsupport.IntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

/** 같은 refresh token 으로 동시에 재발급한다. 여러 트랜잭션이 필요해 롤백 대신 직접 지운다. */
@IntegrationTest
class ConcurrentReissueIntegrationTest {

    private static final String EMAIL = "concurrent-reissue@example.com";
    private static final int REQUESTS = 8;

    @Autowired
    private AuthService authService;
    @Autowired
    private RefreshTokenService refreshTokenService;
    @Autowired
    private JwtTokenProvider jwtTokenProvider;
    @Autowired
    private MemberRepository memberRepository;

    private Member member;

    @AfterEach
    void cleanUp() {
        refreshTokenService.delete(EMAIL);
        memberRepository.delete(member);
    }

    @Test
    void 동시에_재발급하면_하나만_성공한다() throws Exception {
        member = memberRepository.save(Member.builder()
                .email(EMAIL).password("x").nickname("동시재발급").role(MemberRole.USER).build());
        String refreshToken = jwtTokenProvider.generateRefreshToken(EMAIL);
        refreshTokenService.save(EMAIL, refreshToken, Duration.ofDays(7));

        ExecutorService pool = Executors.newFixedThreadPool(REQUESTS);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < REQUESTS; i++) {
            results.add(pool.submit(() -> {
                start.await();
                try {
                    authService.reissue(refreshToken);
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }));
        }
        start.countDown();

        int succeeded = 0;
        for (Future<Boolean> result : results) {
            if (result.get(30, TimeUnit.SECONDS)) succeeded++;
        }
        pool.shutdown();

        assertThat(succeeded).isEqualTo(1);
    }
}
