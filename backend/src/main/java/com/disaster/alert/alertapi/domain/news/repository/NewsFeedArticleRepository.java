package com.disaster.alert.alertapi.domain.news.repository;

import com.disaster.alert.alertapi.domain.news.model.NewsFeedArticle;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface NewsFeedArticleRepository extends JpaRepository<NewsFeedArticle, Long> {

    List<NewsFeedArticle> findByPublishedAtGreaterThanEqualAndPublishedAtLessThanOrderByPublishedAtAsc(
            LocalDateTime from, LocalDateTime toExclusive);

    /** 같은 번호를 다시 받으면 덮어쓴다 — 수집이 마지막 쪽을 겹쳐 받는다. */
    @Modifying
    @Query(value = """
            INSERT INTO news_feed_article (yna_no, title, published_at) VALUES (:ynaNo, :title, :publishedAt)
            ON CONFLICT (yna_no) DO UPDATE SET title = EXCLUDED.title, published_at = EXCLUDED.published_at
            """, nativeQuery = true)
    void upsert(@Param("ynaNo") Long ynaNo, @Param("title") String title,
                @Param("publishedAt") LocalDateTime publishedAt);
}
