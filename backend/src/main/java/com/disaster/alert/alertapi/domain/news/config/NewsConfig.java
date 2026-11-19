package com.disaster.alert.alertapi.domain.news.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(NewsProperties.class)
public class NewsConfig {
}
