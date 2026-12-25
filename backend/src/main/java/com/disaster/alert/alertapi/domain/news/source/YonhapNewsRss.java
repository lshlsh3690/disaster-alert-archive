package com.disaster.alert.alertapi.domain.news.source;

import com.disaster.alert.alertapi.domain.news.model.NewsFeedArticle;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * 연합뉴스 RSS 를 기사 목록으로 읽는다. 제목·원문 주소·발행 시각·사진 주소만 쓰고 본문 요약은 버린다(피드의 "무단 전재·재배포 금지").
 * 사진은 파일을 저장하지 않고 연합뉴스 서버의 주소만 쓴다.
 */
public final class YonhapNewsRss {

    private static final String ARTICLE_PREFIX = "https://www.yna.co.kr/";
    private static final String IMAGE_PREFIX = "https://img.yna.co.kr/";
    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    private static final int TITLE_LENGTH = 500;
    private static final int URL_LENGTH = 500;

    private YonhapNewsRss() {
    }

    /**
     * RSS 본문에서 기사를 읽는다. 제목·연합뉴스 주소·발행 시각 중 하나라도 없는 항목은 버린다.
     *
     * <p>xml : RSS 2.0 본문
     *
     * <p>xml -> [기사]
     * <p>예 : {@code <item><title>청도 주택서 불</title><link>https://www.yna.co.kr/view/AKR1</link>...} -> [(주소, 제목, 시각, 사진)]
     */
    public static List<NewsFeedArticle> parse(String xml) {
        Document document = read(xml);
        // 점검 안내 같은 다른 문서를 "기사 0건" 으로 받지 않는다
        if (!"rss".equals(document.getDocumentElement().getTagName())
                || document.getElementsByTagName("channel").getLength() == 0) {
            throw new NewsFeedException("연합뉴스 RSS 형식이 아니다");
        }
        NodeList items = document.getElementsByTagName("item");
        List<NewsFeedArticle> articles = new ArrayList<>(); // articles : 읽은 기사
        for (int i = 0; i < items.getLength(); i++) {
            Element item = (Element) items.item(i);
            String title = text(item, "title");                           // 기사 제목
            String url = text(item, "link");                              // 기사 원문 주소
            LocalDateTime publishedAt = publishedAt(text(item, "pubDate")); // 한국 시간
            // 다른 곳의 주소는 화면에 걸지 않는다
            if (title.isEmpty() || !url.startsWith(ARTICLE_PREFIX) || url.length() > URL_LENGTH || publishedAt == null) {
                continue;
            }
            articles.add(new NewsFeedArticle(url,
                    title.length() > TITLE_LENGTH ? title.substring(0, TITLE_LENGTH) : title, publishedAt,
                    imageUrl(item)));
        }
        return articles;
    }

    /**
     * 외부 문서를 읽지 않도록 막고 XML 로 읽는다. 읽지 못하면 {@link NewsFeedException}.
     *
     * <p>xml -> XML 문서
     * <p>예 : "점검 중" -> NewsFeedException
     */
    private static Document read(String xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // DOCTYPE 을 거절해 외부 파일·주소를 읽는 공격을 막는다
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            byte[] bytes = (xml == null ? "" : xml).getBytes(StandardCharsets.UTF_8);
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
        } catch (ParserConfigurationException | SAXException | IOException e) {
            throw new NewsFeedException("연합뉴스 RSS 를 읽지 못했다: " + e.getClass().getSimpleName());
        }
    }

    /**
     * 기사의 첫 사진 주소를 꺼낸다. 연합뉴스 사진이 없으면 null (유튜브 영상 등은 쓰지 않는다).
     *
     * <p>item -> 사진 주소
     * <p>예 : {@code <media:content url="https://img.yna.co.kr/a.jpg">} -> "https://img.yna.co.kr/a.jpg"
     */
    private static String imageUrl(Element item) {
        NodeList media = item.getElementsByTagName("media:content");
        for (int i = 0; i < media.getLength(); i++) {
            String url = ((Element) media.item(i)).getAttribute("url"); // 첨부 주소
            if (url.startsWith(IMAGE_PREFIX) && url.length() <= URL_LENGTH) {
                return url;
            }
        }
        return null;
    }

    /**
     * 항목 안 태그의 글자를 꺼낸다. 없으면 빈 문자열.
     *
     * <p>(item, tag) -> 글자
     * <p>예 : (item, "title") -> "청도 주택서 불"
     */
    private static String text(Element item, String tag) {
        NodeList nodes = item.getElementsByTagName(tag);
        return nodes.getLength() == 0 ? "" : nodes.item(0).getTextContent().trim();
    }

    /**
     * RSS 발행 시각을 한국 시간으로 바꾼다. 읽지 못하면 null.
     *
     * <p>value -> 한국 시간
     * <p>예 : "Fri, 25 Dec 2026 19:18:11 +0900" -> 2026-12-25T19:18:11
     */
    private static LocalDateTime publishedAt(String value) {
        try {
            return ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .withZoneSameInstant(KOREA).toLocalDateTime();
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
