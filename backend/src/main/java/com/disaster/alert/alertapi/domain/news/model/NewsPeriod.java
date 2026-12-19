package com.disaster.alert.alertapi.domain.news.model;

import java.time.LocalDateTime;

/**
 * 사건 기사로 인정하는 발행 기간(FR-004): 첫 알림 일자 00:00 ~ 마지막 알림 날짜 + graceDays 의 하루 끝까지
 * (구글 검색어의 일 단위와 맞춤).
 *
 * <p>시작을 자정으로 당기는 이유는 문자보다 몇 시간 먼저 나온 속보도 같은 사건이기 때문이고,
 * 끝에 여유 일수를 두는 이유는 사건 후속 보도가 며칠 뒤에 나오기 때문이다(research R5).
 */
public record NewsPeriod(LocalDateTime firstAlertAt, LocalDateTime lastAlertAt, int graceDays) {

    public boolean includes(LocalDateTime publishedAt) {
        LocalDateTime start = firstAlertAt.toLocalDate().atStartOfDay();
        // 끝은 시각이 아니라 날짜 단위 — 그다음 날 00:00 직전까지 포함한다
        LocalDateTime endExclusive = lastAlertAt.toLocalDate().plusDays(graceDays + 1L).atStartOfDay();
        return !publishedAt.isBefore(start) && publishedAt.isBefore(endExclusive);
    }
}
