package com.disaster.alert.alertapi.domain.news.config;

import com.disaster.alert.alertapi.domain.news.model.NewsRefreshPolicy;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchThrottle;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.Duration;

@Configuration
@EnableConfigurationProperties(NewsProperties.class)
public class NewsConfig {

    @Bean
    public NewsRefreshPolicy newsRefreshPolicy(NewsProperties properties) {
        return new NewsRefreshPolicy(properties.refreshHours());
    }

    /** 출처 호출 간격은 전역이라 빈 하나를 공유해야 한다. */
    @Bean
    public NewsSearchThrottle newsSearchThrottle(NewsProperties properties) {
        return new NewsSearchThrottle(Clock.systemUTC(), properties.minIntervalMs(), properties.maxWaitMs(),
                Duration.ofMinutes(properties.refusalPauseMinutes()));
    }
}
