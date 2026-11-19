package com.disaster.alert.alertapi.domain.news.source;

import com.disaster.alert.alertapi.domain.news.model.NewsItem;

import java.util.List;

/**
 * 구글 뉴스 RSS 응답을 기사 목록으로 바꾼다(FR-012, research R4). JDK 만 쓰는 순수 클래스.
 *
 * <p>// Red 단계 뼈대 — 구현은 Green 에서
 */
public final class GoogleNewsRssParser {

    private GoogleNewsRssParser() {
    }

    public static List<NewsItem> parse(String xml) {
        return List.of();
    }
}
