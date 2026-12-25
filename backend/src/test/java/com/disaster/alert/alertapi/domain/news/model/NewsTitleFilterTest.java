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

    /** 대조에 쓰는 지역 — 별칭은 시군구 전체 이름과 줄인 이름, 시도 필수 조건은 없다. */
    private static final NewsRegionName REGION = new NewsRegionName("청도", List.of("청도군", "청도"), List.of(), List.of());
    /** 핵심어(폭염 동의어 일부). */
    private static final List<String> KEYWORDS = List.of("폭염", "열사병");
    /** 사건 기간: 7/18 15:30 첫 알림 ~ 7/20 10:00 마지막 알림 + 여유 3일 → 7/18 00:00 ~ 7/23 10:00. */
    private static final NewsPeriod PERIOD =
            new NewsPeriod(LocalDateTime.of(2026, 7, 18, 15, 30), LocalDateTime.of(2026, 7, 20, 10, 0), 3);
    /** 기간 안의 발행 시각. */
    private static final LocalDateTime IN_PERIOD = LocalDateTime.of(2026, 7, 19, 9, 0);

    private static NewsItem item(String title, String url, LocalDateTime publishedAt) {
        return new NewsItem(title, "언론사", url, publishedAt, null);
    }

    @Test
    @DisplayName("지역명은 있는데 핵심어가 없는 제목은 버린다")
    void dropsTitleWithoutKeyword() {
        // 준비: 첫 기사는 "청도"만 있고 사건 이야기가 아니다(지역 소식 혼입), 둘째는 지역과 핵심어가 모두 있다
        NewsItem regionOnly = item("청도군 소싸움 축제 개막", "u1", IN_PERIOD);
        NewsItem both = item("청도군 폭염 속 열사병 환자 속출", "u2", IN_PERIOD);

        // 실행: 두 기사를 한 번에 거른다
        List<NewsItem> result = NewsTitleFilter.filter(List.of(regionOnly, both), REGION, KEYWORDS, PERIOD, 5);

        // 검증: 핵심어가 없는 기사는 빠지고 둘 다 있는 기사만 남는다
        assertThat(result).containsExactly(both);
    }

    @Test
    @DisplayName("제목에 지역명과 핵심어가 둘 다 있고 기간 안이면 남긴다")
    void keepsTitleWithRegionAndKeyword() {
        // 준비: 별칭 "청도"(줄인 형태)와 핵심어 "열사병"이 모두 있는 제목
        NewsItem both = item("청도 열사병 사망 잇따라", "u1", IN_PERIOD);

        // 실행
        List<NewsItem> result = NewsTitleFilter.filter(List.of(both), REGION, KEYWORDS, PERIOD, 5);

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
        List<NewsItem> result = NewsTitleFilter.filter(List.of(late, inside), REGION, KEYWORDS, PERIOD, 5);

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
        List<NewsItem> result = NewsTitleFilter.filter(input, REGION, KEYWORDS, PERIOD, 5);

        // 검증: 중복(u0 두 번째)은 빠지고, 출처가 준 순서대로 u0~u4 다섯 건만 남는다
        assertThat(result).extracting(NewsItem::url).containsExactly("u0", "u1", "u2", "u3", "u4");
    }

    @Test
    @DisplayName("여러 시도에 있는 시군구는 제목에 시도 이름이 없으면 버린다")
    void dropsAmbiguousSigunguWithoutSido() {
        // 준비: 부산 중구 사건인데 출처 검색은 "중구"가 든 다른 도시 기사도 섞어 준다
        NewsRegionName busanJung = NewsRegionName.of("부산광역시 중구");
        NewsItem seoul = item("서울 중구 상가 화재", "u1", IN_PERIOD);
        NewsItem busan = item("부산 중구 상가 화재", "u2", IN_PERIOD);

        // 실행: 핵심어는 "화재"
        List<NewsItem> result = NewsTitleFilter.filter(List.of(seoul, busan), busanJung, List.of("화재"), PERIOD, 5);

        // 검증: 두 제목 모두 "중구"+"화재"는 있지만, 시도가 맞는 부산 기사만 남는다.
        // Red 단계 뼈대는 시도 조건을 보지 않아 서울 기사까지 남기므로 실패한다
        assertThat(result).containsExactly(busan);
    }

    /**
     * 핵심어는 지명이 아니라 "집중호우"·"대형산불"처럼 다른 한글 단어에 그대로 붙어 쓰이는 게 흔하다.
     * 지명 오탐을 막으려고 넣은 경계 검사(앞 글자가 한글이면 불인정)를 핵심어에도 그대로 적용했다가
     * 이런 정상 표기까지 탈락하는 회귀가 났다 — code-reviewer 재검토(커밋 2e48b402 리뷰)로 발견.
     */
    @Test
    @DisplayName("핵심어는 다른 한글 단어에 붙어 있어도(집중호우 등) 인정한다")
    void keywordMatchIgnoresWordBoundary() {
        // 준비: "호우"가 "집중호우"에 붙어 있다 — 지명이었다면 경계 검사로 탈락했을 모양
        NewsItem glued = item("청도군 집중호우로 도로 통제", "u1", IN_PERIOD);

        // 실행: 핵심어 목록에 "호우"를 넣어 확인한다(이 클래스 상단 KEYWORDS 는 폭염 동의어라 새로 만든다)
        List<NewsItem> result = NewsTitleFilter.filter(List.of(glued), REGION, List.of("호우"), PERIOD, 5);

        // 검증: 지명과 달리 핵심어는 순수 부분 문자열로 봐야 하므로 남는다
        assertThat(result).containsExactly(glued);
    }

    /**
     * "서구"는 "대구 서구"의 별칭이자 "달서구"의 뒷부분이기도 하다. 부분 문자열로만 대조하면 전혀 다른
     * 구(달서구)의 기사를 "서구" 사건으로 잘못 붙인다 — code-reviewer 지적(커밋 62049b53 리뷰)으로
     * 발견된 버그. 제목 앞 글자가 한글이면 더 큰 지명의 일부로 보고 인정하지 않아야 한다.
     */
    @Test
    @DisplayName("다른 구 이름 뒤에 붙어 나오는 동명 시군구는 독립된 이름으로 보지 않는다")
    void doesNotMatchSigunguGluedInsideAnotherGuName() {
        // 준비: 대구 서구 사건인데, 제목 조건(시도 "대구" + 시군구 "서구")만 보면 "달서구" 기사도 걸려든다
        NewsRegionName daeguSeo = NewsRegionName.of("대구광역시 서구");
        NewsItem dalseo = item("대구 달서구 상가 화재", "u1", IN_PERIOD);
        NewsItem seo = item("대구 서구 상가 화재", "u2", IN_PERIOD);

        // 실행
        List<NewsItem> result = NewsTitleFilter.filter(List.of(dalseo, seo), daeguSeo, List.of("화재"), PERIOD, 5);

        // 검증: "서구"가 "달서구"의 일부로만 들어있는 기사는 빠지고, 독립된 "서구"만 남는다
        assertThat(result).containsExactly(seo);
    }

    /**
     * "광주" 하나만으로 경기도 광주시 기사까지 걸리는 걸 막는다 — code-reviewer 재검토(커밋 303620b9
     * 리뷰)로 발견된 버그. 배제 별칭("경기")이 있으면 다른 조건이 다 맞아도 버려야 한다.
     */
    @Test
    @DisplayName("배제 별칭이 제목에 있으면 다른 조건을 다 만족해도 버린다")
    void dropsTitleWithExcludedAlias() {
        // 준비: 전남광주통합특별시가 시도 전체로 대표 지역인 사건 — "광주"만으로는 경기도 광주시와 겹친다
        NewsRegionName mergedSidoWhole = NewsRegionName.of("전남광주통합특별시");
        NewsItem gyeonggi = item("경기 광주시, 폭염경보 발효…무더위쉼터 운영", "u1", IN_PERIOD);
        NewsItem jeonnamGwangju = item("광주 폭염특보 확대", "u2", IN_PERIOD);

        // 실행: 핵심어는 "폭염"
        List<NewsItem> result = NewsTitleFilter.filter(List.of(gyeonggi, jeonnamGwangju), mergedSidoWhole,
                List.of("폭염"), PERIOD, 5);

        // 검증: 지명·핵심어·기간 조건은 둘 다 맞지만, "경기 광주"가 있는 쪽은 배제 별칭에 걸려 버려진다
        assertThat(result).containsExactly(jeonnamGwangju);
    }

    /**
     * 배제 별칭을 단독 "경기"가 아니라 "경기 광주"류 구절로 좁혀야 하는 이유 — "경기"는 운동 경기·경기
     * 침체처럼 지역과 무관하게 아주 흔히 쓰는 일반 명사다. 2차 code-reviewer 재검토(커밋 94e9e084 리뷰)로
     * 발견된 회귀: 단독 "경기"로 배제하면 이런 정상 기사까지 버려진다.
     */
    @Test
    @DisplayName("배제 구절과 무관하게 '경기'(운동 경기 등 일반 명사)만 있는 제목은 버리지 않는다")
    void doesNotDropTitleWithUnrelatedGyeonggiWord() {
        // 준비: 전남광주 시도 전체 사건 — "광주"는 맞고 "경기"는 야구 경기를 뜻할 뿐 경기도가 아니다
        NewsRegionName mergedSidoWhole = NewsRegionName.of("전남광주통합특별시");
        NewsItem baseballGame = item("광주 폭우에 프로야구 경기 우천 취소", "u1", IN_PERIOD);

        // 실행: 핵심어는 "폭우"
        List<NewsItem> result = NewsTitleFilter.filter(List.of(baseballGame), mergedSidoWhole,
                List.of("폭우"), PERIOD, 5);

        // 검증: 단독 "경기"는 배제 대상이 아니므로 정상 기사로 남는다
        assertThat(result).containsExactly(baseballGame);
    }

    @Test
    @DisplayName("사건 기간의 끝은 마지막 알림 날짜 + 여유 일수의 하루 끝까지다")
    void periodEndIsInclusiveOfWholeLastDay() {
        // 준비: 마지막 알림 7/20 06:00, 여유 3일 → 끝 날짜는 7/23. 7/23 09:00 은 마지막 알림 시각(06:00)+3일보다 뒤다
        NewsPeriod morningPeriod =
                new NewsPeriod(LocalDateTime.of(2026, 7, 18, 15, 30), LocalDateTime.of(2026, 7, 20, 6, 0), 3);
        NewsItem sameDay = item("청도군 폭염 후속 보도", "u1", LocalDateTime.of(2026, 7, 23, 9, 0));

        // 실행
        List<NewsItem> result = NewsTitleFilter.filter(List.of(sameDay), REGION, KEYWORDS, morningPeriod, 5);

        // 검증: 기간은 시각이 아니라 일 단위라 그날 안에 나온 후속 보도는 남아야 한다.
        // 현재 구현은 7/23 06:00 에서 끊어 이 기사를 버리므로 실패한다
        assertThat(result).containsExactly(sameDay);
    }

    @Test
    @DisplayName("저장 한도를 넘는 링크의 기사는 빼고, 그 뒤 기사로 건수를 채운다")
    void skipsItemsThatCannotBeStored() {
        LocalDateTime at = LocalDateTime.of(2026, 1, 1, 10, 0);
        NewsItem tooLong = new NewsItem("청도 호우", "x", "https://news.example/" + "a".repeat(1000), at, null);
        NewsItem fits = new NewsItem("청도 호우 피해", "x", "https://news.example/ok", at, null);

        assertThat(NewsTitleFilter.filter(java.util.List.of(tooLong, fits), NewsRegionName.of("경상북도 청도군"),
                java.util.List.of("호우"), new NewsPeriod(at, at, 3), 1)).containsExactly(fits);
    }

    @Test
    @DisplayName("한 글자 핵심어 '불'은 홀로 쓰였을 때만 맞고 '산불'·'불법'에는 맞지 않는다")
    void singleSyllableKeywordMustStandAlone() {
        LocalDateTime at = LocalDateTime.of(2026, 1, 1, 10, 0);
        NewsItem fire = new NewsItem("청도 주택서 불…1명 부상", "x", "u1", at, null);
        NewsItem forest = new NewsItem("청도 산불감시원 채용", "x", "u2", at, null);
        NewsItem illegal = new NewsItem("청도 불법 주정차 단속", "x", "u3", at, null);

        assertThat(NewsTitleFilter.filter(java.util.List.of(fire, forest, illegal), NewsRegionName.of("경상북도 청도군"),
                java.util.List.of("불"), new NewsPeriod(at, at, 3), 5)).containsExactly(fire);
    }
}
