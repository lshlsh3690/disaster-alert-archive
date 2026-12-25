package com.disaster.alert.alertapi.domain.news.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EventNewsSearchTest {

    private final EventNewsSearch search =
            EventNewsSearch.first(1L, NewsSearchStatus.NONE, LocalDateTime.of(2026, 1, 1, 10, 0));

    @Test
    @DisplayName("쉼표가 든 핵심어는 저장했다 읽어도 하나다")
    void keepsCommaInsideKeyword() {
        search.rememberKeywords(List.of("1,2-디클로로에탄", "누출"));

        assertThat(search.keywordList()).containsExactly("1,2-디클로로에탄", "누출");
    }

    @Test
    @DisplayName("뽑았는데 핵심어가 없었던 것과 아직 안 뽑은 것을 구분한다")
    void remembersEmptyExtraction() {
        assertThat(search.keywordsExtracted()).isFalse();

        search.rememberKeywords(List.of());

        assertThat(search.keywordsExtracted()).isTrue();
        assertThat(search.keywordList()).isEmpty();
    }
}
