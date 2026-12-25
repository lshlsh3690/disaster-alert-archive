package com.disaster.alert.alertapi.domain.news.source;

import com.disaster.alert.alertapi.domain.news.model.NewsFeedArticle;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class YonhapNewsRssTest {

    @Test
    @DisplayName("제목·원문 주소·발행 시각을 읽고, 연합뉴스가 아닌 주소와 시각이 없는 항목은 버린다")
    void parsesArticles() {
        // 정상 항목 : 시각은 UTC 로 온 것
        String valid = "<item><title><![CDATA[청도 주택서 불]]></title>"
                + "<link>https://www.yna.co.kr/view/AKR1</link><pubDate>Fri, 25 Dec 2026 10:18:11 +0000</pubDate>"
                + "<media:content url=\"https://www.youtube.com/v/1\"/>"
                + "<media:content url=\"https://img.yna.co.kr/photo/a.jpg\"/></item>";
        // 다른 곳의 주소
        String otherSite = "<item><title>광고</title>"
                + "<link>https://example.com/a</link><pubDate>Fri, 25 Dec 2026 19:00:00 +0900</pubDate></item>";
        // 발행 시각 없음
        String noDate = "<item><title>시각 없음</title><link>https://www.yna.co.kr/view/AKR2</link></item>";

        // 호출 : RSS 본문을 기사 목록으로
        List<NewsFeedArticle> articles = YonhapNewsRss.parse(
                "<rss><channel>" + valid + otherSite + noDate + "</channel></rss>");

        // 정상 항목 하나만 남는다
        assertThat(articles).hasSize(1);
        // 원문 주소 그대로
        assertThat(articles.get(0).getUrl()).isEqualTo("https://www.yna.co.kr/view/AKR1");
        // CDATA 안 제목
        assertThat(articles.get(0).getTitle()).isEqualTo("청도 주택서 불");
        // 유튜브는 건너뛰고 연합뉴스 사진
        assertThat(articles.get(0).getImageUrl()).isEqualTo("https://img.yna.co.kr/photo/a.jpg");
        // UTC 10:18 -> 한국 19:18
        assertThat(articles.get(0).getPublishedAt()).isEqualTo(LocalDateTime.of(2026, 12, 25, 19, 18, 11));
    }

    @Test
    @DisplayName("XML 이 아니거나 DOCTYPE 이 든 응답은 0건이 아니라 오류다")
    void rejectsBrokenResponse() {
        // 점검 안내 같은 글자
        assertThatThrownBy(() -> YonhapNewsRss.parse("점검 중")).isInstanceOf(NewsFeedException.class);
        // 외부 파일을 끼워 넣는 문서
        assertThatThrownBy(() -> YonhapNewsRss.parse(
                "<!DOCTYPE rss [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><rss>&x;</rss>"))
                .isInstanceOf(NewsFeedException.class);
    }
}
