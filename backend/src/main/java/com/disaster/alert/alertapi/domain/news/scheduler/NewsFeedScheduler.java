package com.disaster.alert.alertapi.domain.news.scheduler;

import com.disaster.alert.alertapi.domain.news.config.NewsProperties;
import com.disaster.alert.alertapi.domain.news.service.NewsFeedCollector;
import com.disaster.alert.alertapi.domain.news.source.NewsFeedException;
import com.disaster.alert.alertapi.domain.news.source.YonhapNewsClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 뉴스 수집 주기 실행. {@code @Scheduled} 는 prod 프로필에서만 켜진다(SchedulingConfig). */
@Component
@RequiredArgsConstructor
@Slf4j
public class NewsFeedScheduler {

    private final NewsFeedCollector collector;
    private final YonhapNewsClient client;
    private final NewsProperties properties;

    @Scheduled(initialDelay = 30_000, fixedDelayString = "${news.collect-interval-ms}")
    public void collect() {
        if (!properties.enabled() || !client.configured()) {
            return;
        }
        try {
            collector.collect();
        } catch (NewsFeedException e) {
            // 다음 실행이 이어 받는다. 기사는 부가 정보라 error 로 올리지 않는다
            log.warn("뉴스 수집 실패: {}", e.getMessage());
        }
    }
}
