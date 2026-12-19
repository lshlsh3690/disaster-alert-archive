package com.disaster.alert.alertapi.domain.news.source;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import com.disaster.alert.alertapi.domain.news.model.NewsItem;
import lombok.extern.slf4j.Slf4j;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * 구글 뉴스 RSS 응답을 기사 목록으로 바꾼다(FR-012, research R4). JDK 만 쓰는 순수 클래스.
 *
 * <p>구글은 제목 끝에 " - 언론사"를 붙이고 발행 시각을 GMT 로 준다. 그대로 쓰면 언론사가 두 번 나오고
 * 시각이 9시간 어긋나 기간 필터가 틀어진다.
 */
@Slf4j
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class GoogleNewsRssParser {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    /**
     * @return 응답에 담긴 순서대로의 기사. 제목·링크·발행 시각이 없거나 발행 시각을 읽을 수 없는 item 은 건너뛴다
     * @throws IllegalArgumentException XML 이 아니거나 읽을 수 없을 때(호출한 쪽이 출처 거부로 처리한다)
     */
    public static List<NewsItem> parse(String xml) {
        Document doc = readDocument(xml);
        NodeList itemNodes = doc.getElementsByTagName("item");
        List<NewsItem> items = new ArrayList<>();
        for (int i = 0; i < itemNodes.getLength(); i++) {
            NewsItem item = toItem((Element) itemNodes.item(i));
            if (item != null) {
                items.add(item);
            }
        }
        return items;
    }

    private static NewsItem toItem(Element item) {
        String rawTitle = text(item, "title");
        String link = text(item, "link");
        String pubDate = text(item, "pubDate");
        if (rawTitle == null || link == null || pubDate == null) {
            return null;
        }
        String press = text(item, "source");
        // 제목 꼬리 " - 언론사" 는 언론사 이름이 확인될 때만 뗀다 — 제목 안의 " - " 를 잘못 자르지 않게
        String suffix = press == null ? null : " - " + press;
        String title = suffix != null && rawTitle.endsWith(suffix)
                ? rawTitle.substring(0, rawTitle.length() - suffix.length())
                : rawTitle;
        // RSS 시각은 GMT(RFC 1123) — 한국 시간으로 바꿔 사건 기간과 같은 기준으로 비교한다
        try {
            LocalDateTime publishedAt = ZonedDateTime.parse(pubDate, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .withZoneSameInstant(KST).toLocalDateTime();
            return new NewsItem(title, press, link, publishedAt);
        } catch (DateTimeParseException e) {
            // 형식이 다른 기사 하나(예: "UTC" 표기) 때문에 나머지 기사까지 잃지 않도록 그 기사만 건너뛴다.
            // 다만 아무 흔적도 안 남기면 "관련 기사 없음"과 구분이 안 되므로 warn 으로 남긴다 — 구글이 응답
            // 형식을 바꿔 전건이 이 분기를 타도 이 로그로만 알아챌 수 있다(이 레포는 로그가 유일한 신호).
            log.warn("뉴스 RSS pubDate 를 읽을 수 없어 건너뜀 — link={}, pubDate={}", link, pubDate);
            return null;
        }
    }

    /** item 안의 첫 해당 태그 텍스트. 없거나 비었으면 null. */
    private static String text(Element item, String tag) {
        NodeList nodes = item.getElementsByTagName(tag);
        if (nodes.getLength() == 0) {
            return null;
        }
        String value = nodes.item(0).getTextContent().trim();
        return value.isEmpty() ? null : value;
    }

    private static Document readDocument(String xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // 외부 응답이므로 XXE 를 막는다 — DTD 자체를 금지하고 외부 엔티티 로딩도 끈다
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder()
                    .parse(new InputSource(new StringReader(xml)));
        } catch (Exception e) {
            throw new IllegalArgumentException("구글 뉴스 RSS 를 읽을 수 없다", e);
        }
    }
}
