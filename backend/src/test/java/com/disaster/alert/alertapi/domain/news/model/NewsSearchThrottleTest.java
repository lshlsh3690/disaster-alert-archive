package com.disaster.alert.alertapi.domain.news.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 구글 호출 사이의 전역 최소 간격과 거부 시 일시 중지를 고정한다.
 *
 * <p>사건 화면이 크롤러에 열려도 구글 호출은 시간당 일정 횟수로 묶여야 하고, 구글이 거부하면 한동안 멈춰야 한다.
 * Red 단계 뼈대의 reserve 는 항상 0(바로 호출)을 돌려줘서, 두 번째 호출이 2000 이어야 한다는 단언과
 * 거부 뒤 -1 이어야 한다는 단언이 실패한다.
 */
class NewsSearchThrottleTest {

    /** 테스트가 시간을 직접 움직이는 시계. */
    private static class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-11-19T00:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }

        void advance(Duration d) {
            now = now.plus(d);
        }
    }

    @Test
    @DisplayName("첫 요청은 바로, 같은 시각의 두 번째 요청은 최소 간격만큼 기다리라고 답한다")
    void secondRequestWaitsForMinInterval() {
        // 준비: 최소 간격 2초, 대기 상한 5초, 거부 중지 30분
        NewsSearchThrottle throttle =
                new NewsSearchThrottle(new MutableClock(), 2_000, 5_000, Duration.ofMinutes(30));

        // 실행: 시각이 전혀 흐르지 않은 채 두 번 예약한다
        long first = throttle.reserve();
        long second = throttle.reserve();

        // 검증: 첫 요청은 앞 차례가 없어 0, 두 번째는 첫 요청 뒤 2초 지점이라 2000ms 기다린다
        assertThat(first).isZero();
        assertThat(second).isEqualTo(2_000);
    }

    @Test
    @DisplayName("거부를 기록하면 중지 시간 동안 검색하지 않는다(-1)")
    void pausesAfterRefusal() {
        // 준비: 거부 중지 30분
        MutableClock clock = new MutableClock();
        NewsSearchThrottle throttle = new NewsSearchThrottle(clock, 2_000, 5_000, Duration.ofMinutes(30));

        // 실행: 구글이 거부했다고 알리고, 10분이 지난 뒤 예약한다(아직 30분 안)
        throttle.recordRefusal();
        clock.advance(Duration.ofMinutes(10));

        // 검증: 중지 중이라 -1(검색하지 말고 저장된 목록을 쓴다)
        assertThat(throttle.reserve()).isEqualTo(-1);
    }
}
