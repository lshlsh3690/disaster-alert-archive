package com.disaster.alert.alertapi.domain.news.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 사건 대표 지역명에서 "검색할 이름"과 "제목에서 찾을 별칭"을 만드는 규칙을 고정한다.
 *
 * <p>뉴스 제목은 "경상북도 청도군"이 아니라 "청도"나 "청도군"으로 쓴다. 그래서 시군구가 있으면 시군구로,
 * 없으면 시도 약칭으로 검색해야 기사가 잡힌다. Red 단계 뼈대는 query "" 와 빈 별칭을 돌려줘 둘 다 단언에서 실패한다.
 */
class NewsRegionNameTest {

    @Test
    @DisplayName("시군구가 있으면 시군구로 검색하고, 끝 글자를 뗀 형태와 뗀 전 형태를 모두 제목 대조에 쓴다")
    void usesSigunguWithAndWithoutSuffix() {
        // 준비 + 실행: 시도 + 시군구 형태의 대표 지역명으로 검색 이름과 별칭을 만든다
        NewsRegionName name = NewsRegionName.of("경상북도 청도군");

        // 검증: 기사 제목에 "청도"로도 "청도군"으로도 나오므로 검색은 짧은 쪽, 대조는 둘 다
        assertThat(name.query()).isEqualTo("청도");
        assertThat(name.aliases()).contains("청도군", "청도");
    }

    @Test
    @DisplayName("시군구가 없고 시도만 있으면 시도 약칭으로 검색한다")
    void usesSidoAbbreviationWhenNoSigungu() {
        // 준비 + 실행: 시도 전체 알림이라 시군구 토큰이 없는 지역명
        NewsRegionName name = NewsRegionName.of("경상북도");

        // 검증: 기사는 "경상북도"보다 "경북"으로 더 많이 쓰므로 약칭이 검색 이름, 정식 이름도 대조에 남긴다
        assertThat(name.query()).isEqualTo("경북");
        assertThat(name.aliases()).contains("경상북도", "경북");
    }

    /**
     * 여러 시도에 같은 이름이 있는 시군구("중구"는 서울·부산·대구…)는 시군구 이름만으로 검색하면 다른 도시 기사가 섞인다.
     * 그래서 시도 약칭을 검색어에 붙이고, 제목에도 시도 이름이 있어야 한다는 조건을 둔다.
     * Red 단계 뼈대는 query "중구", requiredAliases 빈 목록을 돌려줘 둘 다 단언에서 실패한다.
     */
    @Test
    @DisplayName("여러 시도에 있는 시군구 이름은 시도 약칭을 붙여 검색하고 제목에 시도가 있어야 한다")
    void ambiguousSigunguRequiresSido() {
        // 준비 + 실행: "중구"는 서울·부산·대구·인천·대전·울산에 모두 있다
        NewsRegionName name = NewsRegionName.of("부산광역시 중구");

        // 검증: 검색은 "부산 중구", 제목 조건은 "부산"(또는 부산광역시)이 필수
        assertThat(name.query()).isEqualTo("부산 중구");
        assertThat(name.requiredAliases()).contains("부산");
    }

    /**
     * 2026-07 광주광역시·전라남도가 전남광주통합특별시로 합쳐졌지만, 기사는 여전히 옛 이름 "광주"를 쓴다.
     * 검색어에 새 통합 시도 이름("전남광주")을 붙이면 "광주 동구 화재" 같은 실제 기사가 출처 단계에서부터
     * 안 걸린다 — code-reviewer 지적(커밋 62049b53 리뷰)으로 발견된 버그.
     */
    @Test
    @DisplayName("전남광주통합특별시 소속 구는 검색어에 기사가 실제로 쓰는 옛 이름 '광주'를 붙인다")
    void mergedSidoUsesArticleFacingNameInQuery() {
        // 준비 + 실행: 통합 시도의 "동구" — 광주광역시 시절에도, 지금도 기사는 "광주 동구"로 쓴다
        NewsRegionName name = NewsRegionName.of("전남광주통합특별시 동구");

        // 검증: 검색어는 "전남광주 동구"가 아니라 "광주 동구"여야 실제 기사를 찾는다.
        // 제목 대조용 필수 별칭에는 신·구 이름을 모두 남겨 어느 쪽으로 써도 통과하게 한다.
        assertThat(name.query()).isEqualTo("광주 동구");
        assertThat(name.requiredAliases()).contains("광주", "전남");
    }

    /**
     * 시군구 없이 시도 전체("전남광주통합특별시")가 대표 지역인 사건도 같은 옛 이름 문제가 있다 —
     * code-reviewer 재검토(커밋 2e48b402 리뷰)로 발견된, 시군구 분기와 짝이 되는 버그.
     */
    @Test
    @DisplayName("전남광주통합특별시가 시도 전체로 대표 지역이어도 검색어·별칭에 옛 이름을 쓴다")
    void mergedSidoWholeRegionUsesArticleFacingNames() {
        // 준비 + 실행: 시군구 토큰 없이 시도 하나만 있는 대표 지역명
        NewsRegionName name = NewsRegionName.of("전남광주통합특별시");

        // 검증: "전남광주"로 검색하면 "광주"·"전남" 기사를 놓친다. 둘 중 어느 쪽 사건인지 구분할 정보가
        // 없으므로 검색어는 "광주"로 좁히고, 제목 대조용 별칭에는 "전남"도 남겨 둔다.
        assertThat(name.query()).isEqualTo("광주");
        assertThat(name.aliases()).contains("광주", "전남");
    }

    /**
     * "광주" 하나만으로는 경기도 광주시(별개 지자체, 기사는 "경기 광주시"로 쓴다)와 겹친다 — code-reviewer
     * 재검토(커밋 303620b9 리뷰)로 발견된, 시도 전체 분기에만 있던 버그.
     */
    @Test
    @DisplayName("전남광주통합특별시가 시도 전체로 대표 지역이면 경기도 광주시를 배제 대상으로 둔다")
    void mergedSidoWholeRegionExcludesGyeonggiGwangju() {
        // 준비 + 실행
        NewsRegionName name = NewsRegionName.of("전남광주통합특별시");

        // 검증: 배제 별칭은 "경기" 단독이 아니라 "경기 광주"류 지명 구절이어야 한다 — 단독 "경기"는
        // "야구 경기"·"경기 침체"처럼 흔한 일반 명사라 그걸로 좁히면 정상 기사까지 버린다(2차 code-reviewer
        // 재검토로 발견된 회귀, 커밋 94e9e084 리뷰)
        assertThat(name.excludedAliases()).contains("경기 광주");
        assertThat(name.excludedAliases()).noneMatch(alias -> alias.equals("경기"));
    }
}
