package com.disaster.alert.alertapi.domain.news.model;

import java.time.LocalDateTime;

/**
 * 사건 기사로 인정하는 발행 기간(FR-004): 첫 알림 일자 00:00 ~ 마지막 알림 + graceDays.
 *
 * <p>// Red 단계 뼈대 — 구현은 Green 에서
 */
public record NewsPeriod(LocalDateTime firstAlertAt, LocalDateTime lastAlertAt, int graceDays) {

    public boolean includes(LocalDateTime publishedAt) {
        return false;
    }
}
