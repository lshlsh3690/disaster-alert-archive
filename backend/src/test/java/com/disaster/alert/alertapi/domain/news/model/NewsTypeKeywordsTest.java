package com.disaster.alert.alertapi.domain.news.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 재난 유형 → 기사 제목에서 찾을 동의어 표를 고정한다.
 *
 * <p>기사는 "폭염"이라는 단어 대신 "열사병"·"온열 질환"으로 쓰는 일이 많아 유형 이름만으로는 관련 기사를 놓친다.
 * Red 단계 뼈대는 빈 목록을 돌려줘 두 테스트 모두 단언에서 실패한다.
 */
class NewsTypeKeywordsTest {

    @Test
    @DisplayName("폭염은 폭염·열사병·온열을 모두 돌려준다")
    void heatWaveHasSynonyms() {
        // 검증: 유형 이름 외에 기사에 자주 나오는 말이 함께 들어 있어야 한다
        assertThat(NewsTypeKeywords.of("폭염")).contains("폭염", "열사병", "온열");
    }

    @Test
    @DisplayName("표에 없는 유형은 유형 이름 하나만 돌려준다")
    void unknownTypeFallsBackToItsName() {
        // 검증: 표에 없는 유형은 동의어를 추측해 넣지 않는다 — 엉뚱한 단어로 기사가 걸리지 않게
        assertThat(NewsTypeKeywords.of("교통통제")).containsExactly("교통통제");
    }
}
