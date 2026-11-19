package com.disaster.alert.alertapi.domain.news.model;

import java.util.List;

/**
 * 사건 대표 지역명에서 만든 검색용 이름과 제목 대조용 별칭(FR-003a, research R5).
 *
 * <p>// Red 단계 뼈대 — 구현은 Green 에서
 *
 * @param query   검색에 쓸 지역 이름 하나
 * @param aliases 제목 대조에 쓸 별칭 목록
 */
public record NewsRegionName(String query, List<String> aliases) {

    public static NewsRegionName of(String primaryRegionName) {
        return new NewsRegionName("", List.of());
    }
}
