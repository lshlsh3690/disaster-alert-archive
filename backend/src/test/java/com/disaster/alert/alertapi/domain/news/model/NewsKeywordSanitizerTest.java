package com.disaster.alert.alertapi.domain.news.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * LLM 이 뽑은 핵심어를 검색에 쓰기 전에 거르는 규칙을 고정한다.
 *
 * <p>LLM 은 사람 이름·지역명·"안전" 같은 일반어를 섞어 내기도 한다. 이름은 개인 정보 검색이 되고, 지역명과 일반어는
 * 검색 범위를 무의미하게 넓힌다. Red 단계 뼈대는 빈 목록을 돌려줘 두 테스트 모두 단언에서 실패한다.
 */
class NewsKeywordSanitizerTest {

    @Test
    @DisplayName("OOO씨 형태, 지역 별칭, 일반어는 뺀다")
    void removesPersonNamesRegionAliasesAndGenericWords() {
        // 준비: "홍길동씨"는 사람 이름(FR-011), "대전"은 지역 별칭과 같음, "안전"은 일반어, "늑대"만 쓸 만한 핵심어
        List<String> raw = List.of("홍길동씨", "늑대", "대전", "안전");

        // 실행: 지역 별칭 ["대전"] 을 함께 넘긴다
        List<String> result = NewsKeywordSanitizer.sanitize(raw, List.of("대전"), List.of());

        // 검증: 구체적인 사건 단어 하나만 남는다
        assertThat(result).containsExactly("늑대");
    }

    @Test
    @DisplayName("걸러도 3개 이상 남으면 앞의 2개만 쓴다")
    void keepsAtMostTwo() {
        // 준비: 모두 일반어도 지역명도 아닌 3개 — 검색어가 많을수록 OR 이 넓어져 엉뚱한 기사가 걸린다
        List<String> raw = List.of("낙석", "정령치로", "통제구간");

        // 실행
        List<String> result = NewsKeywordSanitizer.sanitize(raw, List.of("남원"), List.of());

        // 검증: LLM 이 앞쪽에 더 중요한 단어를 적으므로 앞에서 2개
        assertThat(result).containsExactly("낙석", "정령치로");
    }

    @Test
    @DisplayName("전화번호·차량번호와 저장 한도를 넘는 긴 말은 핵심어에서 뺀다")
    void dropsContactsPlatesAndOverlongWords() {
        assertThat(NewsKeywordSanitizer.sanitize(
                java.util.List.of("010-1234-5678", "12가3456", "1588-1234", "가".repeat(41), "낙석"), java.util.List.of(), java.util.List.of()))
                .containsExactly("낙석");
    }
}
