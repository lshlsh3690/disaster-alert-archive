package com.disaster.alert.alertapi.domain.news.model;

import com.disaster.alert.alertapi.domain.event.model.MissingPersonIdentity;
import com.disaster.alert.alertapi.domain.news.source.NewsFeedException;
import com.disaster.alert.alertapi.domain.news.source.YonhapNewsRss;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NewsReviewCasesTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 12, 25, 12, 0);

    @Test
    void missingNoticeWithoutSsi() {
        // "씨" 없이 "군" 으로 부른 실종 문자
        assertThat(MissingPersonIdentity.isMissingNotice("실종자 홍길동군(남,10세)을 찾습니다.")).isTrue();
        // 나이가 없는 물놀이 주의 문자는 대상이 아니다
        assertThat(MissingPersonIdentity.isMissingNotice("하천 실종 사고에 주의하세요.")).isFalse();
    }

    @Test
    void nameWithoutSsiIsNotKeyword() {
        // 입력 : 모델이 "씨" 를 뗀 이름을 돌려줌
        List<String> result = NewsKeywordSanitizer.sanitize(
                List.of("홍길동", "낙석"), List.of(), List.of("홍길동씨가 낙석에 고립"));
        assertThat(result).containsExactly("낙석");
    }

    @Test
    void baseballGameIsNotGyeonggiGwangju() {
        NewsRegionName region = NewsRegionName.of("경기도 광주시");
        // 운동 "경기" 와 옛 광주 기사
        assertThat(titles(region, "광주 폭우에 프로야구 경기 우천 취소")).isEmpty();
        assertThat(titles(region, "경기 광주 폭우 피해")).containsExactly("경기 광주 폭우 피해");
    }

    @Test
    void longerNameIsAnotherPlace() {
        NewsRegionName region = NewsRegionName.of("서울특별시");
        assertThat(titles(region, "과천 서울랜드 폭우")).isEmpty();
        // 조사가 붙은 표기는 유지
        assertThat(titles(region, "서울에 폭우")).containsExactly("서울에 폭우");
    }

    @Test
    void wordsAttachedToRegionStay() {
        // 지역명에 바로 붙여 쓴 정상 제목
        assertThat(titles(NewsRegionName.of("경상북도 청도군"), "청도산불 폭우로 진화"))
                .containsExactly("청도산불 폭우로 진화");
        assertThat(titles(NewsRegionName.of("부산광역시"), "부산항 폭우 피해")).containsExactly("부산항 폭우 피해");
        assertThat(titles(NewsRegionName.of("경기도 광주시"), "[경기] 광주시 폭우")).containsExactly("[경기] 광주시 폭우");
    }

    @Test
    void htmlPageIsNotFeed() {
        // 점검 안내 페이지
        assertThatThrownBy(() -> YonhapNewsRss.parse("<html><body>점검 중</body></html>"))
                .isInstanceOf(NewsFeedException.class);
        assertThat(YonhapNewsRss.parse("<rss><channel></channel></rss>")).isEmpty();
    }

    private static List<String> titles(NewsRegionName region, String title) {
        NewsItem item = new NewsItem(title, "연합뉴스", "u", AT, null);
        return NewsTitleFilter.filter(List.of(item), region, List.of("폭우"), NewsPeriod.of("호우", AT, AT, 1), 5)
                .stream().map(NewsItem::title).toList();
    }
}
