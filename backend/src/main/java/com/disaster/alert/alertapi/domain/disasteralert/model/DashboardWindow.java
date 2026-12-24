package com.disaster.alert.alertapi.domain.disasteralert.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * 대시보드 요약이 세는 두 기간(오늘, 최근 7일)의 시작 시각. 둘 다 KST 자정이다.
 * <p>예: KST 오늘 2026-12-24 → 오늘 2026-12-24T00:00, 최근 7일 2026-12-18T00:00
 *
 * <p>{@code createdAt} 은 타임존 없는 TIMESTAMP 에 KST 벽시계 값으로 저장되므로 KST 날짜에서 자정을 만든다.
 * 최근 7일은 오늘을 포함해 앞의 6일까지이며, 프론트엔드 {@code lib/kstDate.ts} 의 날짜 범위와 같다.
 */
public record DashboardWindow(LocalDateTime todayStart, LocalDateTime weekStart) {

    public static final ZoneId KST = ZoneId.of("Asia/Seoul");
    public static final int WEEK_DAYS = 7;

    /**
     * KST 날짜 하나로 두 기간의 시작 시각을 만든다.
     * <p>예: 2026-01-03 → 오늘 2026-01-03T00:00, 최근 7일 2025-12-28T00:00
     */
    public static DashboardWindow of(LocalDate kstToday) {
        return new DashboardWindow(kstToday.atStartOfDay(), kstToday.minusDays(WEEK_DAYS - 1).atStartOfDay());
    }

    /**
     * 지금 KST 날짜로 두 기간의 시작 시각을 만든다.
     * <p>예: 서버 시간대가 UTC 여도 2026-12-24T16:00Z(KST 12-25 01:00) → 오늘 2026-12-25T00:00
     */
    public static DashboardWindow now() {
        return of(LocalDate.now(KST));
    }
}
