package com.disaster.alert.alertapi.domain.event.dto;

import com.disaster.alert.alertapi.domain.event.model.DisasterEvent;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 이벤트 상세 응답 — 메타 + 타임라인(소속 재난문자 시간순).
 */
public record EventDetailResponse(
        Long id,
        String eventTitle,
        String primaryDisasterType,
        String primaryRegionName,
        String primaryRegionCode,
        boolean active,
        LocalDateTime firstAlertAt,
        LocalDateTime lastAlertAt,
        int alertCount,
        List<EventAlertItem> timeline,
        String translatedTitle,
        String language,
        // 기록관 영구 링크(/archive/events/{representativeSn})용 대표 알림 sn. 사건 ID 는 백필 때 바뀌어 링크에 못 쓴다
        Long representativeSn,
        // 실종자 문자가 든 사건. 화면이 관련 기사 영역을 처음부터 두지 않는다(specs/010 FR-000)
        boolean missingPerson
) {
    public static EventDetailResponse of(DisasterEvent e, LocalDateTime now, List<EventAlertItem> timeline,
                                         Long representativeSn, boolean missingPerson) {
        return of(e, now, timeline, null, null, representativeSn, missingPerson);
    }

    /** translatedTitle/language 는 lang=ko(또는 미지원) 시 null. timeline 항목 번역은 EventAlertItem. */
    public static EventDetailResponse of(DisasterEvent e, LocalDateTime now, List<EventAlertItem> timeline,
                                         String translatedTitle, String language, Long representativeSn,
                                         boolean missingPerson) {
        return new EventDetailResponse(
                e.getId(),
                e.getEventTitle(),
                e.getPrimaryDisasterType(),
                e.getPrimaryRegionName(),
                e.getPrimaryRegionCode(),
                e.isActive(now),
                e.getFirstAlertAt(),
                e.getLastAlertAt(),
                e.getAlertCount(),
                timeline,
                translatedTitle,
                language,
                representativeSn,
                missingPerson
        );
    }
}
