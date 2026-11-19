package com.disaster.alert.alertapi.domain.news.model;

import java.time.Clock;
import java.time.Duration;

/**
 * 출처 호출 사이의 전역 최소 간격과 거부 시 일시 중지를 관리한다(FR-009, research R2).
 *
 * <p>// Red 단계 뼈대 — 구현은 Green 에서
 */
public class NewsSearchThrottle {

    private final Clock clock;
    private final long minIntervalMs;
    private final long maxWaitMs;
    private final Duration refusalPause;

    public NewsSearchThrottle(Clock clock, long minIntervalMs, long maxWaitMs, Duration refusalPause) {
        this.clock = clock;
        this.minIntervalMs = minIntervalMs;
        this.maxWaitMs = maxWaitMs;
        this.refusalPause = refusalPause;
    }

    /** 0 = 바로 호출, 양수 = 기다릴 ms, -1 = 지금은 검색하지 않는다. */
    public synchronized long reserve() {
        return 0;
    }

    public synchronized void recordRefusal() {
    }
}
