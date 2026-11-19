package com.disaster.alert.alertapi.domain.news.model;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * 출처 호출 사이의 전역 최소 간격과 거부 시 일시 중지를 관리한다(FR-009, research R2).
 *
 * <p>요청은 자기 차례를 예약하고, 차례가 대기 상한보다 뒤면 기다리지 않고 포기해 요청 스레드를 오래 잡지 않는다.
 * 단일 인스턴스 가정이라 상태를 메모리에만 둔다(분산 제한은 쓰지 않기로 했다). 시계는 생성자로 받아 테스트에서 조작한다.
 */
public class NewsSearchThrottle {

    private final Clock clock;
    private final long minIntervalMs;
    private final long maxWaitMs;
    private final Duration refusalPause;

    /** 다음 호출이 허용되는 가장 이른 시각 — 예약할 때마다 minIntervalMs 만큼 뒤로 민다. */
    private Instant nextAllowedAt = Instant.EPOCH;
    /** 출처가 거부한 뒤 이 시각까지는 검색하지 않는다. */
    private Instant pausedUntil = Instant.EPOCH;

    public NewsSearchThrottle(Clock clock, long minIntervalMs, long maxWaitMs, Duration refusalPause) {
        this.clock = clock;
        this.minIntervalMs = minIntervalMs;
        this.maxWaitMs = maxWaitMs;
        this.refusalPause = refusalPause;
    }

    /** 0 = 바로 호출, 양수 = 기다릴 ms(최대 maxWaitMs), -1 = 지금은 검색하지 않는다(중지 중이거나 차례가 너무 뒤). */
    public synchronized long reserve() {
        Instant now = clock.instant();
        // 1) 거부로 중지 중이면 예약도 하지 않는다 — 중지 동안 차례가 쌓이면 풀린 뒤 한꺼번에 몰린다
        if (now.isBefore(pausedUntil)) {
            return -1;
        }
        // 2) 앞선 예약이 남아 있으면 그 시각까지 기다려야 한다
        long waitMs = Math.max(0, Duration.between(now, nextAllowedAt).toMillis());
        // 3) 대기 상한을 넘으면 포기한다 — 예약하지 않아 뒤따르는 요청의 차례를 밀지 않는다
        if (waitMs > maxWaitMs) {
            return -1;
        }
        // 4) 내 차례를 예약한다: 다음 사람은 내 호출 시각 + 최소 간격 뒤
        nextAllowedAt = now.plusMillis(waitMs).plusMillis(minIntervalMs);
        return waitMs;
    }

    /** 출처가 거부했음을 기록해 중지 시간 동안 {@link #reserve()} 가 -1 을 돌려주게 한다. */
    public synchronized void recordRefusal() {
        pausedUntil = clock.instant().plus(refusalPause);
    }
}
