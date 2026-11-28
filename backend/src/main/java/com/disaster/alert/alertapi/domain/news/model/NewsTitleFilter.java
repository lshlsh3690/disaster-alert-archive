package com.disaster.alert.alertapi.domain.news.model;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 출처가 준 기사에서 제목 조건(지역 별칭 그리고 핵심어)·기간·중복·건수 제한을 적용한다(FR-001, FR-003a, FR-004).
 *
 * <p>출처 검색은 느슨해 같은 지역의 다른 소식이나 한참 뒤 기사가 섞여 오므로 호출한 쪽이 다시 거른다.
 */
public final class NewsTitleFilter {

    private NewsTitleFilter() {
    }

    /** 출처가 준 순서를 유지하며 조건을 만족하는 기사만 최대 {@code max} 건 돌려준다. */
    public static List<NewsItem> filter(List<NewsItem> items, NewsRegionName region,
                                        List<String> keywords, NewsPeriod period, int max) {
        // 링크로 중복을 판정한다 — 같은 기사가 여러 검색어에 걸려 두 번 올 수 있다.
        // 제목·기간 조건을 통과한 기사만 링크를 기록해야 탈락한 기사가 같은 링크의 통과본을 막지 않는다
        Set<String> seenUrls = new HashSet<>();
        return items.stream()
                .filter(item -> containsAny(item.title(), region.aliases()))
                // 여러 시도에 있는 시군구는 시도 이름도 있어야 한다 — 다른 도시의 같은 이름 기사를 막는다
                .filter(item -> region.requiredAliases().isEmpty() || containsAny(item.title(), region.requiredAliases()))
                .filter(item -> containsAny(item.title(), keywords))
                .filter(item -> period.includes(item.publishedAt()))
                .filter(item -> seenUrls.add(item.url()))
                .limit(max)
                .collect(Collectors.toList());
    }

    private static boolean containsAny(String title, List<String> words) {
        return words.stream().anyMatch(title::contains);
    }
}
