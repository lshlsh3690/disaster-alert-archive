package com.disaster.alert.alertapi.domain.news.scheduler;

import com.disaster.alert.alertapi.domain.news.config.NewsProperties;
import com.disaster.alert.alertapi.domain.news.service.NewsFeedCollector;
import com.disaster.alert.alertapi.domain.news.source.NewsFeedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** 뉴스 수집 주기 실행. {@code @Scheduled} 는 prod 프로필에서만 켜진다(SchedulingConfig). */
@Component
@RequiredArgsConstructor
@Slf4j
public class NewsFeedScheduler {

    private final NewsFeedCollector collector;
    private final NewsProperties properties;

    // 다른 @Scheduled 작업과 스레드를 나눠, 출처가 느려도 재난문자 수집·푸시가 밀리지 않게 한다
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "news-feed");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicBoolean running = new AtomicBoolean();

    @Scheduled(initialDelay = 30_000, fixedDelayString = "${news.collect-interval-ms}")
    public void collect() {
        if (!properties.enabled() || !running.compareAndSet(false, true)) {
            return;
        }
        executor.execute(this::run);
    }

    private void run() {
        try {
            collector.collect();
        } catch (NewsFeedException e) {
            // 다음 실행이 이어 받는다. 기사는 부가 정보라 error 로 올리지 않는다
            log.warn("뉴스 수집 실패: {}", e.getMessage());
        } finally {
            running.set(false);
        }
    }
}
