package com.disaster.alert.alertapi.domain.news.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * 사건 관련 뉴스 기사 설정({@code application.yml} 의 {@code news.*}). 값마다의 이유는 yml 주석과
 * specs/010-news-event-link/research.md 에 있다.
 *
 * @param enabled          false 면 기사 API 가 HIDDEN 을 돌려주고 수집·LLM 호출을 하지 않는다
 * @param refreshHours     다시 검색하는 주기
 * @param graceDays        마지막 알림 뒤 며칠까지 발행된 기사를 사건 기사로 보나(화재는 1일)
 * @param maxArticles      사건당 표시·저장 기사 수
 * @param feedUrls         수집할 연합뉴스 RSS 주소
 */
@ConfigurationProperties(prefix = "news")
public record NewsProperties(
        boolean enabled,
        int refreshHours,
        int graceDays,
        int maxArticles,
        List<String> feedUrls
) {
}
