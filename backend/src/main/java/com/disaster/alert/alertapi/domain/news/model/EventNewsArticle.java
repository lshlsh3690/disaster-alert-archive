package com.disaster.alert.alertapi.domain.news.model;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 사건에 붙은 기사 한 건. 생성 뒤 바뀌지 않으며, 목록을 바꿀 때는 사건 단위로 지우고 다시 넣는다.
 *
 * <p>본문·요약은 저장하지 않는다(FR-003). {@code position} 은 출처가 준 순서로 표시 순서에만 쓰고 화면에
 * 보이지 않는다(FR-006).
 */
@Entity
@Table(name = "event_news_article")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EventNewsArticle {

    // V153 의 열 길이. 넘는 기사는 저장 전에 거른다(NewsTitleFilter)
    static final int URL_LENGTH = 1000;
    static final int TITLE_LENGTH = 500;
    static final int PRESS_LENGTH = 100;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "representative_sn", nullable = false)
    private Long representativeSn;

    @Column(name = "url", nullable = false, length = URL_LENGTH)
    private String url;

    @Column(name = "title", nullable = false, length = TITLE_LENGTH)
    private String title;

    @Column(name = "press", length = PRESS_LENGTH)
    private String press;

    @Column(name = "published_at", nullable = false)
    private LocalDateTime publishedAt;

    @Column(name = "image_url", length = 500)
    private String imageUrl;

    @Column(name = "position", nullable = false)
    private int position;

    private EventNewsArticle(Long representativeSn, NewsItem item, int position) {
        this.representativeSn = representativeSn;
        this.url = item.url();
        this.title = item.title();
        this.press = item.press();
        this.publishedAt = item.publishedAt();
        this.imageUrl = item.imageUrl();
        this.position = position;
    }

    /** 출처가 준 기사를 사건에 붙인다(저장은 호출한 쪽 몫). */
    public static EventNewsArticle of(Long representativeSn, NewsItem item, int position) {
        return new EventNewsArticle(representativeSn, item, position);
    }
}
