package com.disaster.alert.alertapi.domain.news.dto;

import com.disaster.alert.alertapi.domain.news.model.EventNewsArticle;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 사건 관련 기사 응답 (GET /api/v1/news/events/{sn}, 계약: specs/010-news-event-link/contracts/news-api.md).
 *
 * @param representativeSn 해석된 대표 sn. 사건에 묶이지 않은 알림이면 null
 * @param status           화면이 그릴 상태
 * @param source           출처 식별자(화면 출처 표기용). HIDDEN 이면 null
 * @param searchedAt       마지막 검색 시도 시각(KST). 검색한 적 없으면 null
 * @param articles         표시 순서대로. FOUND 가 아니면 빈 목록. 순위·점수는 넣지 않는다(FR-006)
 * @param searchUrl        기사가 없을 때 화면이 여는 뉴스 검색 주소. HIDDEN 이면 null
 */
public record EventNewsResponse(
        Long representativeSn,
        Status status,
        String source,
        LocalDateTime searchedAt,
        List<Article> articles,
        String searchUrl
) {

    public enum Status {
        /** 기사 1건 이상 */
        FOUND,
        /** 찾았으나 없음, 또는 기타 유형인데 핵심어가 없음 */
        NONE,
        /** 지금 찾을 수 없고 저장된 목록도 없음 */
        UNAVAILABLE,
        /** 실종자 사건, 사건에 묶이지 않은 알림, 기능 꺼짐 — 기사 영역을 그리지 않는다 */
        HIDDEN
    }

    public record Article(String title, String press, LocalDateTime publishedAt, String url, String imageUrl) {

        public static Article from(EventNewsArticle article) {
            return new Article(article.getTitle(), article.getPress(), article.getPublishedAt(), article.getUrl(),
                    article.getImageUrl());
        }
    }

    public static EventNewsResponse hidden(Long representativeSn) {
        return new EventNewsResponse(representativeSn, Status.HIDDEN, null, null, List.of(), null);
    }
}
