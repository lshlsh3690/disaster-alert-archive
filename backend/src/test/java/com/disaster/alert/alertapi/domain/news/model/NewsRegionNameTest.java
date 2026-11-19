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
}
