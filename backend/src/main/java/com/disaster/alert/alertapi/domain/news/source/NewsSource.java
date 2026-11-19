package com.disaster.alert.alertapi.domain.news.source;

import com.disaster.alert.alertapi.domain.news.model.NewsItem;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchQuery;

import java.util.List;

/**
 * 기사 출처 포트. 지금 구현은 구글 뉴스 RSS 검색 하나지만, 비공식 기능이라 막히면 네이버 검색 API 등으로
 * 바꾸는 것을 전제로 처음부터 포트를 둔다(헌법 VI 예외 — 같은 역할의 연동 대상이 둘 이상이 되는 경계, FR-010).
 */
public interface NewsSource {

    /** 화면 출처 표기와 응답 {@code source} 필드에 쓰는 식별자(예: GOOGLE_NEWS). */
    String id();

    /**
     * 검색 조건에 맞는 기사를 출처가 준 순서대로 돌려준다. 제목 조건·기간 필터는 호출한 쪽이 다시 거른다.
     *
     * @throws NewsSourceException 출처가 실패하거나 거부했을 때({@link NewsSourceException#refused()} 로 구분)
     */
    List<NewsItem> search(NewsSearchQuery query);
}
