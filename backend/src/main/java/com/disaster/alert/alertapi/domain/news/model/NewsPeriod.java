package com.disaster.alert.alertapi.domain.news.model;

import java.time.LocalDateTime;

/**
 * 사건 기사로 인정하는 발행 기간(FR-004): 첫 알림 일자 00:00 ~ 마지막 알림 + graceDays.
 *
 * <p>시작을 자정으로 당기는 이유는 문자보다 몇 시간 먼저 나온 속보도 같은 사건이기 때문이고,
 * 끝에 여유 일수를 두는 이유는 사건 후속 보도가 며칠 뒤에 나오기 때문이다(research R5).
 */
public record NewsPeriod(LocalDateTime firstAlertAt, LocalDateTime lastAlertAt, int graceDays) {

    public boolean includes(LocalDateTime publishedAt) {
        LocalDateTime start = firstAlertAt.toLocalDate().atStartOfDay();
        LocalDateTime end = lastAlertAt.plusDays(graceDays);
        return !publishedAt.isBefore(start) && !publishedAt.isAfter(end);
    }
}
