package com.disaster.alert.alertapi.domain.news.model;

import java.util.List;

/**
 * 재난 유형별 검색·제목 대조 동의어 표(FR-003a, research R5).
 *
 * <p>// Red 단계 뼈대 — 구현은 Green 에서
 */
public final class NewsTypeKeywords {

    private NewsTypeKeywords() {
    }

    public static List<String> of(String disasterType) {
        return List.of();
    }
}
