package com.disaster.alert.alertapi.domain.news.source;

import com.disaster.alert.alertapi.domain.news.config.NewsProperties;
import com.disaster.alert.alertapi.domain.news.model.NewsItem;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchLink;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchQuery;
import com.disaster.alert.alertapi.domain.news.repository.NewsFeedArticleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 모아 둔 연합뉴스에서 사건 기간의 기사를 돌려준다. 지역·핵심어 조건은 호출한 쪽이 거른다.
 * API 가 원문 링크를 주지 않아 링크는 제목으로 여는 뉴스 검색이다.
 */
@Component
@RequiredArgsConstructor
public class YonhapNewsSource implements NewsSource {

    private static final String PRESS = "연합뉴스";

    private final NewsFeedArticleRepository repository;
    private final NewsProperties properties;

    @Override
    public String id() {
        return "YONHAP";
    }

    @Override
    public List<NewsItem> search(NewsSearchQuery query) {
        return repository.findByPublishedAtGreaterThanEqualAndPublishedAtLessThanOrderByPublishedAtAsc(
                        query.from().toLocalDate().atStartOfDay(),
                        query.to().toLocalDate().plusDays(properties.graceDays() + 1L).atStartOfDay())
                .stream()
                .map(a -> new NewsItem(a.getTitle(), PRESS, NewsSearchLink.of(a.getTitle()), a.getPublishedAt()))
                .toList();
    }
}
