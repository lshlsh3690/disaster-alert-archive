package com.disaster.alert.alertapi.domain.news.service;

import com.disaster.alert.alertapi.domain.news.config.NewsProperties;
import com.disaster.alert.alertapi.domain.news.model.NewsFeedArticle;
import com.disaster.alert.alertapi.domain.news.model.NewsItem;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchQuery;
import com.disaster.alert.alertapi.domain.news.repository.NewsFeedArticleRepository;
import com.disaster.alert.alertapi.domain.news.source.NewsFeedException;
import com.disaster.alert.alertapi.domain.news.source.YonhapNewsClient;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
    private NewsProperties properties;

    @MockitoBean
    private YonhapNewsClient client;

    @Test
    @DisplayName("받은 기사를 저장하고, 다시 받으면 덮어쓰며, 출처는 사건 기간의 기사만 원문 링크로 돌려준다")
    void collectsAndServesArticlesInPeriod() {
        String url = "https://www.yna.co.kr/view/TEST1";    // 사건 기간 기사 주소
        String oldUrl = "https://www.yna.co.kr/view/TEST2"; // 한 달 전 기사 주소
        String local = properties.feedUrls().get(0);        // 첫 번째 피드
        String society = properties.feedUrls().get(1);      // 두 번째 피드
        // 첫 피드 : 처음에는 원래 제목, 다음에는 고친 제목
        when(client.fetch(local)).thenReturn(
                List.of(new NewsFeedArticle(url, "청도 주택서 불", AT.plusHours(1), null)),
                List.of(new NewsFeedArticle(url, "청도 주택서 불(종합)", AT.plusHours(1), null)));
        // 두 번째 피드 : 기간 밖 기사
        when(client.fetch(society)).thenReturn(List.of(new NewsFeedArticle(oldUrl, "청도 지난달 소식", AT.minusDays(30), null)));

        // 호출 : 두 번 수집한 뒤 사건 기간으로 검색
        collector.collect();
        collector.collect();
        List<NewsItem> found = source.search(new NewsSearchQuery(List.of("청도"), List.of("불"), AT, AT));

        // 같은 주소는 고친 제목으로 덮어쓴다
        assertThat(repository.findById(url)).get().extracting(NewsFeedArticle::getTitle).isEqualTo("청도 주택서 불(종합)");
        // 기간 안 기사만
        assertThat(found).extracting(NewsItem::title).containsExactly("청도 주택서 불(종합)");
        // 언론사 이름
        assertThat(found.get(0).press()).isEqualTo("연합뉴스");
        // 링크는 원문 주소
        assertThat(found.get(0).url()).isEqualTo(url);
    }

    @Test
    @DisplayName("한 피드가 실패해도 다른 피드는 저장하고 실패를 알린다")
    void keepsOtherFeedWhenOneFails() {
        String url = "https://www.yna.co.kr/view/TEST3"; // 살아 있는 피드의 기사 주소
        // 첫 피드 : 실패
        when(client.fetch(properties.feedUrls().get(0))).thenThrow(new NewsFeedException("실패"));
        // 두 번째 피드 : 정상
        when(client.fetch(properties.feedUrls().get(1))).thenReturn(List.of(new NewsFeedArticle(url, "청도 불", AT, null)));

        // 호출 : 수집은 실패를 던진다
        assertThatThrownBy(collector::collect).isInstanceOf(NewsFeedException.class);

        // 정상 피드의 기사는 저장됐다
        assertThat(repository.findById(url)).isPresent();
    }
}
