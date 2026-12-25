package com.disaster.alert.alertapi.domain.news.repository;

import com.disaster.alert.alertapi.domain.news.model.EventNewsArticle;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface EventNewsArticleRepository extends JpaRepository<EventNewsArticle, Long> {

    /** 사건의 기사 — 출처가 준 순서대로. */
    List<EventNewsArticle> findByRepresentativeSnOrderByPositionAsc(Long representativeSn);

    /** 사건의 기사 목록을 새 검색 결과로 바꾸기 전에 비운다. */
    @Modifying
    @Query("DELETE FROM EventNewsArticle a WHERE a.representativeSn = :sn")
    int deleteByRepresentativeSn(@Param("sn") Long representativeSn);
}
