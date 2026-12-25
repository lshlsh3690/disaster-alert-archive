package com.disaster.alert.alertapi.domain.news.config;

import com.disaster.alert.alertapi.domain.news.model.NewsRefreshPolicy;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;


@Configuration
@EnableConfigurationProperties(NewsProperties.class)
public class NewsConfig {

    @Bean
    public NewsRefreshPolicy newsRefreshPolicy(NewsProperties properties) {
        return new NewsRefreshPolicy(properties.refreshHours());
    }
}
