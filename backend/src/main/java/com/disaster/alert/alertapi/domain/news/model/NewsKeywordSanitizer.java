package com.disaster.alert.alertapi.domain.news.model;

import java.util.List;

/**
 * LLM 이 뽑은 핵심어를 검색에 쓰기 전에 거른다(FR-004a, FR-011, research R6).
 *
 * <p>// Red 단계 뼈대 — 구현은 Green 에서
 */
public final class NewsKeywordSanitizer {

    private NewsKeywordSanitizer() {
    }

    public static List<String> sanitize(List<String> raw, List<String> regionAliases) {
        return List.of();
    }
}
