package com.disaster.alert.alertapi.domain.news.service;

import com.disaster.alert.alertapi.domain.news.model.NewsFeedArticle;
import com.disaster.alert.alertapi.domain.news.model.NewsItem;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchQuery;
import com.disaster.alert.alertapi.domain.news.repository.NewsFeedArticleRepository;
import com.disaster.alert.alertapi.domain.news.source.YonhapNewsClient;
import com.disaster.alert.alertapi.domain.news.source.YonhapNewsPage;
import com.disaster.alert.alertapi.domain.news.source.YonhapNewsSource;
import com.disaster.alert.alertapi.global.testsupport.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

@IntegrationTest
@Transactional
class NewsFeedIntegrationTest {

    private static final LocalDateTime AT = LocalDateTime.of(1999, 5, 1, 10, 0);

    @Autowired
    private NewsFeedCollector collector;
    @Autowired
    private NewsFeedArticleRepository repository;
    @Autowired
    private YonhapNewsSource source;
    @Autowired
    private org.springframework.transaction.support.TransactionTemplate transactionTemplate;

    @MockitoBean
    private YonhapNewsClient client;

    @Test
    @DisplayName("처음 1쪽으로 전체 건수를 알고, 마지막 쪽부터 앞으로 돌아가며 읽는다")
    void cyclesThroughPagesFromTheEnd() {
        when(client.fetch(anyInt(), anyInt())).thenReturn(new YonhapNewsPage(4_200, List.of(), List.of()));
        NewsFeedCollector fresh = new NewsFeedCollector(client, repository, transactionTemplate);

        fresh.collect();
        fresh.collect();

        org.mockito.ArgumentCaptor<Integer> pages = org.mockito.ArgumentCaptor.forClass(Integer.class);
        org.mockito.Mockito.verify(client, org.mockito.Mockito.times(6)).fetch(pages.capture(), anyInt());
        assertThat(pages.getAllValues()).containsExactly(1, 5, 4, 3, 2, 1);
    }

    @Test
    @DisplayName("받은 기사를 저장하고, 다시 받으면 덮어쓰며, 출처는 사건 기간의 기사만 검색 링크로 돌려준다")
    void collectsAndServesArticlesInPeriod() {
        when(client.fetch(anyInt(), anyInt())).thenReturn(
                new YonhapNewsPage(2, List.of(
                        new NewsFeedArticle(990_001L, "청도 주택서 불", AT.plusHours(1)),
                        new NewsFeedArticle(990_002L, "청도 지난달 소식", AT.minusDays(30))), List.of()),
                new YonhapNewsPage(2, List.of(
                        new NewsFeedArticle(990_001L, "청도 주택서 불(종합)", AT.plusHours(1))), List.of()));

        collector.collect();
        collector.collect();
        List<NewsItem> found = source.search(new NewsSearchQuery(List.of("청도"), List.of("불"), AT, AT));

        assertThat(repository.findById(990_001L)).get().extracting(NewsFeedArticle::getTitle).isEqualTo("청도 주택서 불(종합)");
        assertThat(found).extracting(NewsItem::title).containsExactly("청도 주택서 불(종합)");
        assertThat(found.get(0).press()).isEqualTo("연합뉴스");
        assertThat(found.get(0).url()).startsWith("https://search.naver.com/search.naver?where=news&query=");
    }
}
