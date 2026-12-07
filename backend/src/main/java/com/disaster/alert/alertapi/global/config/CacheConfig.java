package com.disaster.alert.alertapi.global.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * /stats 집계 캐시를 JVM 메모리(Caffeine)에 둔다.
 *
 * <p>백엔드가 1대라 인스턴스 간 공유가 필요 없고, 재시작하면 캐시가 비는 것(콜드 스타트)만 감수한다.
 * 인스턴스를 늘리면 인스턴스마다 캐시가 따로 쌓여 최대 {@link #TTL} 만큼 값이 어긋난다.
 */
@EnableCaching
@Configuration
public class CacheConfig {

    static final Duration TTL = Duration.ofMinutes(10);

    /** 캐시 하나당 최대 항목 수. 검색 조건 조합마다 항목이 하나 생겨서 무제한이면 힙이 계속 늘어난다. */
    static final long MAX_ENTRIES_PER_CACHE = 500;

    /**
     * 모든 캐시 이름에 같은 TTL(작성 후 10분)과 항목 상한을 적용한 캐시 관리자를 만든다.
     * <p>예: {@code @Cacheable("stats-sido")} → 10분 뒤 만료, 501번째 서로 다른 검색 조건부터 오래된 항목을 쫓아낸다
     */
    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager cacheManager = new CaffeineCacheManager();
        cacheManager.setCaffeine(Caffeine.newBuilder()
                .expireAfterWrite(TTL)
                .maximumSize(MAX_ENTRIES_PER_CACHE));
        return cacheManager;
    }
}
