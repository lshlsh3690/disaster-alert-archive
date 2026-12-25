package com.disaster.alert.alertapi.domain.news.repository;

import com.disaster.alert.alertapi.domain.news.model.NewsFeedArticle;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface NewsFeedArticleRepository extends JpaRepository<NewsFeedArticle, String> {

    List<NewsFeedArticle> findByPublishedAtGreaterThanEqualAndPublishedAtLessThanOrderByPublishedAtAsc(
            LocalDateTime from, LocalDateTime toExclusive);

    /** 같은 주소를 다시 받으면 덮어쓴다 — 피드는 매번 최신 120건을 겹쳐 준다. */
    @Modifying
    @Query(value = """
            INSERT INTO news_feed_article (url, title, published_at, image_url)
            VALUES (:url, :title, :publishedAt, :imageUrl)
            ON CONFLICT (url) DO UPDATE SET title = EXCLUDED.title, published_at = EXCLUDED.published_at,
                image_url = EXCLUDED.image_url
            """, nativeQuery = true)
    void upsert(@Param("url") String url, @Param("title") String title,
                @Param("publishedAt") LocalDateTime publishedAt, @Param("imageUrl") String imageUrl);
}
