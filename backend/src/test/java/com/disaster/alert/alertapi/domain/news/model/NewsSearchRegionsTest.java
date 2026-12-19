package com.disaster.alert.alertapi.domain.news.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NewsSearchRegionsTest {

    @Test
    @DisplayName("대표 지역 뒤에 문자가 많이 간 시군구를 붙여 3곳까지 고른다")
    void picksPrimaryThenMostAlertedDistricts() {
        // 번진 산불: 의성에서 시작해 안동에 2건, 청송·영양에 1건씩
        List<String> regions = NewsSearchRegions.select("경상북도 의성군", List.of(
                List.of("경상북도 의성군"),
                List.of("경상북도 청송군"),
                List.of("경상북도 안동시 길안면"),
                List.of("경상북도 안동시", "경상북도 영양군")));

        // 안동(2건)이 먼저, 청송과 영양은 1건씩이라 먼저 나온 청송. 읍면동은 시군구로 합친다
        assertThat(regions).containsExactly("경상북도 의성군", "경상북도 안동시", "경상북도 청송군");
    }

    @Test
    @DisplayName("대표 지역이 시도 전체면 같은 시도 시군구는 빼고 다른 시도만 더한다")
    void skipsDistrictsAlreadyCoveredBySidoWidePrimary() {
        // 탈출한 늑대: 대전 전체에서 시작해 청주에도 문자가 갔다
        List<String> regions = NewsSearchRegions.select("대전광역시", List.of(
                List.of("대전광역시 중구"),
                List.of("충청북도 청주시 상당구", "충청북도 청주시 서원구")));

        assertThat(regions).containsExactly("대전광역시", "충청북도 청주시");
    }
}
