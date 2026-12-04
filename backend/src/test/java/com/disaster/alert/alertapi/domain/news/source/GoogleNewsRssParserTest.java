package com.disaster.alert.alertapi.domain.news.source;

import com.disaster.alert.alertapi.domain.news.model.NewsItem;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * 구글 뉴스 RSS 응답을 기사 목록으로 읽는 규칙을 고정한다. 픽스처는 실제 응답(인천 화재 검색)에서 기사 2건만 잘라 둔 것이다.
 *
 * <p>구글은 제목 끝에 " - 언론사"를 붙이고 발행 시각을 GMT 로 준다. 그대로 쓰면 화면에 언론사가 두 번 나오고
 * 시각이 9시간 어긋나 사건 기간 필터가 틀어진다. Red 단계 뼈대는 빈 목록을 돌려줘 두 테스트 모두 단언에서 실패한다.
 */
class GoogleNewsRssParserTest {

    private static String sampleXml() throws IOException {
        return readFixture("/news/google-news-sample.xml");
    }

    private static String readFixture(String path) throws IOException {
        try (InputStream in = GoogleNewsRssParserTest.class.getResourceAsStream(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    @DisplayName("제목 끝의 ' - 언론사' 꼬리를 떼고 언론사는 press 로 따로 읽는다")
    void stripsPressSuffixAndReadsPress() throws IOException {
        // 준비 + 실행: 픽스처 첫 기사의 원래 제목은 "인천 쿠팡 물류센터 화재… 소방청, 국가소방동원령 발령 - 소방방재신문"
        List<NewsItem> items = GoogleNewsRssParser.parse(sampleXml());

        // 검증: 픽스처의 기사는 2건이고, 첫 기사는 꼬리가 없는 제목과 <source> 의 언론사를 갖는다
        assertThat(items).hasSize(2);
        assertThat(items.get(0).title()).isEqualTo("인천 쿠팡 물류센터 화재… 소방청, 국가소방동원령 발령");
        assertThat(items.get(0).press()).isEqualTo("소방방재신문");
    }

    @Test
    @DisplayName("GMT 발행 시각을 한국 시간으로 바꾼다")
    void convertsGmtToKst() throws IOException {
        // 준비 + 실행: 첫 기사 pubDate 는 "Sat, 18 Jul 2026 07:00:00 GMT"
        List<NewsItem> items = GoogleNewsRssParser.parse(sampleXml());

        // 검증: 한국은 GMT+9 라 같은 날 16:00 — 날짜 경계 근처 기사가 하루 어긋나지 않게 하는 변환
        assertThat(items).hasSize(2);
        assertThat(items.get(0).publishedAt()).isEqualTo(LocalDateTime.of(2026, 7, 18, 16, 0));
    }

    /**
     * 기사 하나의 발행 시각 형식이 달라도(RFC 1123 이 못 읽는 "UTC" 표기) 나머지 기사까지 잃지 않는다.
     * 현재 구현은 DateTimeParseException 을 그대로 던져 전체 검색이 실패하므로 첫 단언에서 실패한다.
     */
    @Test
    @DisplayName("발행 시각을 읽을 수 없는 기사는 그 기사만 건너뛴다")
    void skipsOnlyItemWithUnreadableDate() throws IOException {
        // 준비: 3건 중 가운데 기사의 pubDate 가 "Thu, 19 Nov 2026 01:00:00 UTC" — RFC 1123 은 UTC 대신 GMT/오프셋만 읽는다
        String xml = readFixture("/news/google-news-bad-date.xml");

        // 검증 1: 한 기사 때문에 전체 파싱이 예외로 터지면 정상 기사 2건도 못 보여 준다
        assertThatCode(() -> GoogleNewsRssParser.parse(xml)).doesNotThrowAnyException();

        // 검증 2: 읽을 수 있는 앞뒤 기사 2건만 순서대로 남는다
        List<NewsItem> items = GoogleNewsRssParser.parse(xml);
        assertThat(items).extracting(NewsItem::press).containsExactly("소방방재신문", "연합뉴스");
    }
}
