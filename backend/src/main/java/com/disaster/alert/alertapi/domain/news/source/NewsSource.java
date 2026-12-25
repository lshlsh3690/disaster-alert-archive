package com.disaster.alert.alertapi.domain.news.source;

import com.disaster.alert.alertapi.domain.news.model.NewsItem;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchQuery;

import java.util.List;

/**
 * 기사 출처 포트(헌법 VI 예외 — 연동 대상이 실제로 바뀐 경계). 구글 뉴스 RSS -> 재난안전 플랫폼 연합뉴스 API ->
 * 연합뉴스 RSS 로 바꿨다(specs/010-news-event-link research R11·R12).
 */
public interface NewsSource {

    /** 화면 출처 표기와 응답 {@code source} 필드에 쓰는 식별자. */
    String id();

    /** 검색 기간의 기사를 돌려준다. 제목 조건·건수 제한은 호출한 쪽이 거른다. */
    List<NewsItem> search(NewsSearchQuery query);
}
