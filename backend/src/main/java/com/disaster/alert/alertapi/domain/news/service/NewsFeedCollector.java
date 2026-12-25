package com.disaster.alert.alertapi.domain.news.service;

import com.disaster.alert.alertapi.domain.news.config.NewsProperties;
import com.disaster.alert.alertapi.domain.news.model.NewsFeedArticle;
import com.disaster.alert.alertapi.domain.news.repository.NewsFeedArticleRepository;
import com.disaster.alert.alertapi.domain.news.source.YonhapNewsClient;
import com.disaster.alert.alertapi.domain.news.source.NewsFeedException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * 연합뉴스 RSS 를 받아 저장한다.
 *
 * <p>RSS 는 피드마다 최신 120건만 준다(2026-12-25 확인: 지역 피드 약 하루, 사회 피드 약 반나절). 그래서 주기적으로
 * 받아 쌓아 둔다. 수집을 시작하기 전의 기사는 얻을 수 없다. 수집은 {@code NewsFeedScheduler} 의 전용 스레드에서
 * 돌아 재난문자 수집을 막지 않는다.
 */
@Service
@RequiredArgsConstructor
public class NewsFeedCollector {

    private final YonhapNewsClient client;
    private final NewsFeedArticleRepository repository;
    private final TransactionTemplate transactionTemplate;
    private final NewsProperties properties;

    /**
     * 설정한 피드를 모두 받아 저장한다. 한 피드가 실패해도 나머지는 받고, 끝난 뒤 실패를 던진다.
     *
     * <p>설정의 피드 -> news_feed_article 표
     * <p>예 : [사회(실패), 지역] -> 지역 기사 저장 후 NewsFeedException
     */
    public void collect() {
        NewsFeedException failure = null; // failure : 마지막으로 실패한 피드의 오류
        for (String feedUrl : properties.feedUrls()) {
            try {
                save(client.fetch(feedUrl));
            } catch (NewsFeedException e) {
                failure = e; // 다음 피드는 계속 받는다
            } catch (RuntimeException e) {
                // 저장 실패도 같게 다룬다
                failure = new NewsFeedException("연합뉴스 RSS 저장 실패: " + e.getClass().getSimpleName());
            }
        }
        if (failure != null) {
            throw failure;
        }
    }

    /**
     * 기사를 한 트랜잭션으로 저장한다. 같은 주소는 덮어쓴다.
     *
     * <p>articles : 피드에서 읽은 기사
     *
     * <p>[기사] -> news_feed_article 표
     * <p>예 : 같은 주소의 "(종합)" 제목 -> 제목 교체
     */
    private void save(List<NewsFeedArticle> articles) {
        transactionTemplate.executeWithoutResult(tx ->
                articles.forEach(a -> repository.upsert(a.getUrl(), a.getTitle(), a.getPublishedAt(), a.getImageUrl())));
    }
}
