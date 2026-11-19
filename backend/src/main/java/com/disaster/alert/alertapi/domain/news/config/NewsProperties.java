package com.disaster.alert.alertapi.domain.news.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 사건 관련 뉴스 기사 설정({@code application.yml} 의 {@code news.*}). 값마다의 이유는 yml 주석과
 * specs/010-news-event-link/research.md R2·R3·R9 에 있다.
 *
 * @param enabled             false 면 기사 API 가 HIDDEN 을 돌려주고 출처·LLM 을 부르지 않는다
 * @param refreshHours        진행 중 사건 재검색 주기이자 실패한 검색의 재시도 간격
 * @param graceDays           마지막 알림 뒤 며칠까지 발행된 기사를 사건 기사로 보나
 * @param maxArticles         사건당 표시·저장 기사 수
 * @param minIntervalMs       출처 호출 사이 전역 최소 간격
 * @param maxWaitMs           차례가 이보다 뒤면 검색하지 않고 저장 목록만 준다
 * @param refusalPauseMinutes 출처가 거부하면 새 검색을 멈추는 시간
 */
@ConfigurationProperties(prefix = "news")
public record NewsProperties(
        boolean enabled,
        int refreshHours,
        int graceDays,
        int maxArticles,
        long minIntervalMs,
        long maxWaitMs,
        int refusalPauseMinutes
) {
}
