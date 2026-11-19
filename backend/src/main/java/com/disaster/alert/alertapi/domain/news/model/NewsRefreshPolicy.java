package com.disaster.alert.alertapi.domain.news.model;

import java.time.LocalDateTime;

/**
 * 저장된 검색 기록·사건 진행 여부·현재 시각으로 기사를 다시 찾을지 판정한다(FR-008, research R3).
 *
 * <p>// Red 단계 뼈대 — 구현은 Green 에서
 */
public class NewsRefreshPolicy {

    private final int refreshHours;

    public NewsRefreshPolicy(int refreshHours) {
        this.refreshHours = refreshHours;
    }

    public boolean shouldSearch(NewsSearchStatus lastStatus, LocalDateTime lastSearchedAt,
                                boolean active, LocalDateTime now) {
        return false;
    }
}
