package com.disaster.alert.alertapi.domain.news.model;

import java.util.List;

/**
 * 출처가 준 기사에서 제목 조건(지역 별칭 그리고 핵심어)·기간·중복·건수 제한을 적용한다(FR-001, FR-003a, FR-004).
 *
 * <p>// Red 단계 뼈대 — 구현은 Green 에서
 */
public final class NewsTitleFilter {

    private NewsTitleFilter() {
    }

    public static List<NewsItem> filter(List<NewsItem> items, List<String> regionAliases,
                                        List<String> keywords, NewsPeriod period, int max) {
        return List.of();
    }
}
