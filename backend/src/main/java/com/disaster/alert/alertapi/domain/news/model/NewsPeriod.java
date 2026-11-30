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

    // 화재는 당일·다음 날에 보도가 끝난다. 길게 잡으면 같은 지역의 다른 화재가 붙는다(research R11)
    private static final int FIRE_GRACE_DAYS = 1;

    public static NewsPeriod of(String disasterType, LocalDateTime firstAlertAt, LocalDateTime lastAlertAt,
                                int graceDays) {
        int days = "화재".equals(disasterType) ? Math.min(FIRE_GRACE_DAYS, graceDays) : graceDays;
        return new NewsPeriod(firstAlertAt, lastAlertAt, days);
    }

    public boolean includes(LocalDateTime publishedAt) {
        LocalDateTime start = firstAlertAt.toLocalDate().atStartOfDay();
        // 끝은 시각이 아니라 날짜 단위 — 그다음 날 00:00 직전까지 포함한다
        LocalDateTime endExclusive = lastAlertAt.toLocalDate().plusDays(graceDays + 1L).atStartOfDay();
        return !publishedAt.isBefore(start) && publishedAt.isBefore(endExclusive);
    }
}
