package com.disaster.alert.alertapi.domain.disasteralert.dto;

import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterLevel;

import java.time.LocalDateTime;

/**
 * 알림 한 건의 요약과 그 알림이 속한 사건의 대표 sn (disasteralert 맥락 → 다른 맥락 전달용).
 * 엔티티를 밖으로 내보내지 않아 다른 맥락이 지연 로딩 필드를 건드리지 않는다.
 *
 * @param emergencyLevel    화면에 보이는 긴급 단계 문구("안전안내" 등). 값이 없는 알림은 null
 * @param eventId           현재 속한 사건 ID. 사건에 묶이지 않은 알림이면 null
 * @param representativeSn  그 사건의 대표 알림 sn(가장 먼저 발령된 알림). 사건에 묶이지 않았으면 null.
 *                          eventId 와 같은 조회 문장에서 읽어 서로 다른 시점의 값이 섞이지 않는다
 */
public record AlertSummary(
        Long alertId,
        Long sn,
        String message,
        LocalDateTime createdAt,
        String disasterType,
        String emergencyLevel,
        Long eventId,
        Long representativeSn
) {

    /** JPQL 이 엔티티의 enum 값을 그대로 넘기는 생성자. 화면·계약에는 문구로 내려간다. */
    public AlertSummary(Long alertId, Long sn, String message, LocalDateTime createdAt, String disasterType,
                        DisasterLevel emergencyLevel, Long eventId, Long representativeSn) {
        this(alertId, sn, message, createdAt, disasterType,
                emergencyLevel == null ? null : emergencyLevel.getDescription(), eventId, representativeSn);
    }
}
