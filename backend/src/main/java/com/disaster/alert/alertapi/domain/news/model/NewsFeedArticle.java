package com.disaster.alert.alertapi.domain.news.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/** 모아 둔 연합뉴스 기사 한 건. 원문 주소로 구별한다. */
@Entity
@Table(name = "news_feed_article")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class NewsFeedArticle {

    @Id
    @Column(name = "url", length = 500)
    private String url;

    @Column(name = "title", nullable = false, length = 500)
    private String title;

    @Column(name = "published_at", nullable = false)
    private LocalDateTime publishedAt;

    @Column(name = "image_url", length = 500)
    private String imageUrl; // 사진이 없는 기사는 null
}
