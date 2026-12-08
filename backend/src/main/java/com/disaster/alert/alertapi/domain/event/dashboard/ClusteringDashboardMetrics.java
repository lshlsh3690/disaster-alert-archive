package com.disaster.alert.alertapi.domain.event.dashboard;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 관리자 대시보드가 쓰는 순수 계산(JPA·Spring 없음).
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class ClusteringDashboardMetrics {

    /**
     * from~to(양 끝 포함)의 모든 날을 최신 날짜 먼저로 만든다.
     * <p>예: 3월 1일~3월 3일 → [3월 3일, 3월 2일, 3월 1일]
     */
    public static List<LocalDate> fillDays(LocalDate from, LocalDate to) {
        List<LocalDate> days = new ArrayList<>(); // 기록 없는 날도 넣어야 검사가 안 돈 날이 표에서 사라지지 않는다
        for (LocalDate date = to; !date.isBefore(from); date = date.minusDays(1)) {
            days.add(date);
        }
        return days;
    }
}
