package com.disaster.alert.alertapi.domain.news.source;

import com.disaster.alert.alertapi.domain.news.config.NewsProperties;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchQuery;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 구글 뉴스 검색 URI를 만드는 순수 로직을 고정한다(실제 HTTP 호출은 안 한다).
 *
 * <p>이 규칙은 실제 호출 2회로 눈으로 확인했었지만(2026-11-28), 그 확인은 코드에 남지 않는다.
 * 테스트가 없으면 누가 {@code .encode()...buildAndExpand(q)}를 {@code queryParam("q", q)}로
 * "단순화"해도 아무도 모른다 — code-reviewer 지적으로 추가.
 */
class GoogleNewsRssSourceTest {

    /** news.grace-days=3일 때 기준. refreshHours·maxArticles 등 나머지는 이 테스트와 무관하다. */
    private static final GoogleNewsRssSource SOURCE =
            new GoogleNewsRssSource(new NewsProperties(true, 6, 3, 5, 2000, 5000, 30));

    /** raw 쿼리의 {@code q=...} 부분만 떼어 디코딩한다(그 뒤 {@code &hl=ko...}는 다른 파라미터). */
    private static String decodedQ(URI uri) {
        String rawQuery = uri.getRawQuery();
        String rawQ = rawQuery.substring("q=".length(), rawQuery.indexOf("&hl="));
        return URLDecoder.decode(rawQ, StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("검색 기간은 첫 알림 전날부터 마지막 알림 + grace-days + 1일까지다")
    void dateRangeFollowsGraceDaysConfig() {
        // 준비: 첫 알림 11/10, 마지막 알림 11/12, grace-days=3 → before 는 11/16(=12+3+1)
        NewsSearchQuery query = new NewsSearchQuery(List.of("청도"), List.of("폭염"),
                LocalDateTime.of(2026, 11, 10, 9, 0), LocalDateTime.of(2026, 11, 12, 18, 0));

        // 실행
        String q = decodedQ(SOURCE.searchUri(query));

        // 검증: NewsPeriod 가 기사를 받아들이는 끝(마지막 알림 날짜 + grace-days + 1일 00:00 직전)과
        // 구글에 보내는 before: 가 어긋나면, grace-days 를 늘려도 기사가 안 늘어나는 조용한 축소가 생긴다
        assertThat(q).contains("after:2026-11-09").contains("before:2026-11-16");
    }

    @Test
    @DisplayName("띄어쓴 핵심어는 따옴표로 묶어 OR 범위가 단어 하나에 걸리지 않게 한다")
    void quotesPhraseKeywords() {
        // 준비: 핵심어 하나는 단어 하나("늑대"), 하나는 구("퀴어 축제")
        NewsSearchQuery query = new NewsSearchQuery(List.of("대전"), List.of("늑대", "퀴어 축제"),
                LocalDateTime.of(2026, 11, 10, 9, 0), LocalDateTime.of(2026, 11, 12, 18, 0));

        // 실행
        String q = decodedQ(SOURCE.searchUri(query));

        // 검증: 묶지 않으면 "(늑대 OR 퀴어 축제)"가 되어 "축제"에는 OR 가 안 걸린다
        assertThat(q).contains("(늑대 OR \"퀴어 축제\")");
    }

    @Test
    @DisplayName("검색어 속 '+'가 변수로 엄격히 인코딩돼 공백으로 읽히지 않는다")
    void encodesPlusSignStrictly() {
        // 준비: 핵심어에 '+'가 섞여 있다 — 리터럴 쿼리 문자열에 그대로 두면 '+'가 공백으로 해석된다
        NewsSearchQuery query = new NewsSearchQuery(List.of("청도"), List.of("C++"),
                LocalDateTime.of(2026, 11, 10, 9, 0), LocalDateTime.of(2026, 11, 12, 18, 0));

        // 실행
        URI uri = SOURCE.searchUri(query);

        // 검증: raw 쿼리에는 '+'가 %2B 로 인코딩돼 있어야 하고(공백 치환이 아니라 리터럴 보존),
        // 디코딩하면 원래 핵심어가 그대로 나온다
        assertThat(uri.getRawQuery()).contains("%2B");
        assertThat(decodedQ(uri)).contains("C++");
    }

    @Test
    @DisplayName("지역이 여러 곳이면 OR 로 묶고, 두 단어 지역은 괄호로 한 번 더 묶는다")
    void groupsMultipleRegionsWithOr() {
        NewsSearchQuery query = new NewsSearchQuery(List.of("부산 중구", "청도"), List.of("화재"),
                LocalDateTime.of(2026, 11, 10, 9, 0), LocalDateTime.of(2026, 11, 12, 18, 0));

        assertThat(decodedQ(SOURCE.searchUri(query))).startsWith("((부산 중구) OR 청도) (화재) after:");
    }
}
