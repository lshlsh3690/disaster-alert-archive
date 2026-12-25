package com.disaster.alert.alertapi.domain.news.model;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

/**
 * 사건 기사 검색 기록 — 사건(대표 알림 sn)당 1행. 다시 찾을지 판정(NewsRefreshPolicy)과 호출량 관리에 쓴다.
 *
 * <p>사건 번호가 아니라 대표 알림 sn 을 키로 쓴다. 사건 번호는 재클러스터링 백필 때 바뀐다(FR-005).
 * 실패해도 {@code searchedAt} 을 갱신해 요청마다 출처를 다시 부르지 않게 한다(FR-009).
 */
@Entity
@Table(name = "event_news_search")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EventNewsSearch {

    private static final String KEYWORD_DELIMITER = "\n"; // 핵심어에 쉼표가 들 수 있다("1,2-디클로로에탄")

    @Id
    @Column(name = "representative_sn")
    private Long representativeSn;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private NewsSearchStatus status;

    /** 기타 유형이면 LLM 이 뽑아 정리한 검색 핵심어(쉼표 구분). 그 외 유형은 null — 유형 동의어는 코드 표에 있다. */
    @Column(name = "keywords", length = 100)
    private String keywords;

    @Column(name = "searched_at", nullable = false)
    private LocalDateTime searchedAt;

    private EventNewsSearch(Long representativeSn, NewsSearchStatus status, LocalDateTime searchedAt) {
        this.representativeSn = representativeSn;
        this.status = status;
        this.searchedAt = searchedAt;
    }

    /** 첫 검색 결과로 기록을 만든다(저장은 호출한 쪽 몫). */
    public static EventNewsSearch first(Long representativeSn, NewsSearchStatus status, LocalDateTime now) {
        return new EventNewsSearch(representativeSn, status, now);
    }

    public void recordFound(LocalDateTime now) {
        record(NewsSearchStatus.FOUND, now);
    }

    public void recordNone(LocalDateTime now) {
        record(NewsSearchStatus.NONE, now);
    }

    public void recordFailed(LocalDateTime now) {
        record(NewsSearchStatus.FAILED, now);
    }

    /** 검색 핵심어를 기억한다 — 진행 중 사건을 다시 찾을 때도 LLM 을 다시 부르지 않고 재사용한다(FR-004a). */
    public void rememberKeywords(List<String> words) {
        // null = 아직 안 뽑음, 빈 문자열 = 뽑았지만 없음. 둘을 구분해야 유료 추출을 되풀이하지 않는다
        this.keywords = words == null ? null : String.join(KEYWORD_DELIMITER, words);
    }

    /** 저장된 핵심어. 없으면 빈 목록. */
    public boolean keywordsExtracted() {
        return keywords != null;
    }

    public List<String> keywordList() {
        if (keywords == null || keywords.isBlank()) {
            return List.of();
        }
        return Arrays.stream(keywords.split(KEYWORD_DELIMITER)).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private void record(NewsSearchStatus status, LocalDateTime now) {
        this.status = status;
        this.searchedAt = now;
    }
}
