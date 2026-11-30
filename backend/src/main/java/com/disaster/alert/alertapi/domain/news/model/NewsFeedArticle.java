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

/** 모아 둔 연합뉴스 기사 한 건. 번호는 출처가 매긴 값이다. */
@Entity
@Table(name = "news_feed_article")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class NewsFeedArticle {

    @Id
    @Column(name = "yna_no")
    private Long ynaNo;

    @Column(name = "title", nullable = false, length = 500)
    private String title;

    @Column(name = "published_at", nullable = false)
    private LocalDateTime publishedAt;
}
