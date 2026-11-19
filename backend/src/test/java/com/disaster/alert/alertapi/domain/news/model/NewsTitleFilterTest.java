package com.disaster.alert.alertapi.domain.news.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 출처가 준 기사 중 "이 사건의 기사"만 남기는 제목 필터를 고정한다(NewsPeriod 도 여기서 함께 검증).
 *
 * <p>출처 검색은 느슨해서 같은 지역의 다른 소식이나 한참 뒤 기사도 섞여 온다. 제목에 지역과 핵심어가 둘 다 있고
 * 사건 기간 안에 발행된 기사만 보여 줘야 엉뚱한 기사가 사건 화면에 붙지 않는다.
 * Red 단계 뼈대는 빈 목록을 돌려주므로, 모든 테스트는 "남아야 할 기사"를 함께 넣어 단언에서 실패하게 했다.
 */
class NewsTitleFilterTest {

    /** 대조에 쓰는 지역 별칭 — 시군구 전체 이름과 줄인 이름. */
    private static final List<String> ALIASES = List.of("청도군", "청도");
    /** 핵심어(폭염 동의어 일부). */
    private static final List<String> KEYWORDS = List.of("폭염", "열사병");
    /** 사건 기간: 7/18 15:30 첫 알림 ~ 7/20 10:00 마지막 알림 + 여유 3일 → 7/18 00:00 ~ 7/23 10:00. */
    private static final NewsPeriod PERIOD =
            new NewsPeriod(LocalDateTime.of(2026, 7, 18, 15, 30), LocalDateTime.of(2026, 7, 20, 10, 0), 3);
    /** 기간 안의 발행 시각. */
    private static final LocalDateTime IN_PERIOD = LocalDateTime.of(2026, 7, 19, 9, 0);

    private static NewsItem item(String title, String url, LocalDateTime publishedAt) {
        return new NewsItem(title, "언론사", url, publishedAt);
    }

    @Test
    @DisplayName("지역명은 있는데 핵심어가 없는 제목은 버린다")
    void dropsTitleWithoutKeyword() {
        // 준비: 첫 기사는 "청도"만 있고 사건 이야기가 아니다(지역 소식 혼입), 둘째는 지역과 핵심어가 모두 있다
        NewsItem regionOnly = item("청도군 소싸움 축제 개막", "u1", IN_PERIOD);
        NewsItem both = item("청도군 폭염 속 열사병 환자 속출", "u2", IN_PERIOD);

        // 실행: 두 기사를 한 번에 거른다
        List<NewsItem> result = NewsTitleFilter.filter(List.of(regionOnly, both), ALIASES, KEYWORDS, PERIOD, 5);

        // 검증: 핵심어가 없는 기사는 빠지고 둘 다 있는 기사만 남는다
        assertThat(result).containsExactly(both);
    }

    @Test
    @DisplayName("제목에 지역명과 핵심어가 둘 다 있고 기간 안이면 남긴다")
    void keepsTitleWithRegionAndKeyword() {
        // 준비: 별칭 "청도"(줄인 형태)와 핵심어 "열사병"이 모두 있는 제목
        NewsItem both = item("청도 열사병 사망 잇따라", "u1", IN_PERIOD);

        // 실행
        List<NewsItem> result = NewsTitleFilter.filter(List.of(both), ALIASES, KEYWORDS, PERIOD, 5);

        // 검증: 별칭 중 하나, 핵심어 중 하나만 맞아도 통과한다(각 목록 안은 OR, 두 목록 사이는 AND)
        assertThat(result).containsExactly(both);
    }

    @Test
    @DisplayName("사건 기간 밖에 발행된 기사는 버린다")
    void dropsArticlesOutsidePeriod() {
        // 준비: 제목 조건은 모두 맞지만 마지막 알림(7/20) + 3일(7/23)을 한참 넘긴 8/30 기사 vs 기간 안 기사
        NewsItem late = item("청도군 폭염 재판 시작", "u1", LocalDateTime.of(2026, 8, 30, 9, 0));
        NewsItem inside = item("청도군 폭염 피해 집계", "u2", IN_PERIOD);

        // 실행
        List<NewsItem> result = NewsTitleFilter.filter(List.of(late, inside), ALIASES, KEYWORDS, PERIOD, 5);

        // 검증: 비슷한 이름의 다른 해·다른 사건 기사를 막는 것이 기간의 역할
        assertThat(result).containsExactly(inside);
    }

    @Test
    @DisplayName("같은 링크는 한 번만 남기고 최대 건수까지 입력 순서대로 자른다")
    void dedupesByUrlAndLimitsToMax() {
        // 준비: 서로 다른 링크 8건(u0~u7)에 u0 이 한 번 더 끼어 있다 — 한도 5건보다 많다
        List<NewsItem> input = IntStream.rangeClosed(0, 7)
                .mapToObj(i -> item("청도군 폭염 기사 " + i, "u" + i, IN_PERIOD))
                .collect(Collectors.toList());
        input.add(1, item("청도군 폭염 기사 중복", "u0", IN_PERIOD));

        // 실행: 한도 5
        List<NewsItem> result = NewsTitleFilter.filter(input, ALIASES, KEYWORDS, PERIOD, 5);

        // 검증: 중복(u0 두 번째)은 빠지고, 출처가 준 순서대로 u0~u4 다섯 건만 남는다
        assertThat(result).extracting(NewsItem::url).containsExactly("u0", "u1", "u2", "u3", "u4");
    }
}
