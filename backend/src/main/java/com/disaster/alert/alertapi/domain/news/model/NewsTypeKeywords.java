package com.disaster.alert.alertapi.domain.news.model;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * 재난 유형별 검색·제목 대조 동의어 표(FR-003a, research R5).
 *
 * <p>기사는 "폭염" 대신 "열사병"·"온열 질환"으로 쓰는 일이 많아 유형 이름만으로는 놓친다. 표는 실측 때 쓴 시작값이다.
 * "화재→불"은 "불법"·"불편" 같은 단어에 걸려 넣지 않는다.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class NewsTypeKeywords {

    private static final Map<String, List<String>> SYNONYMS = Map.of(
            "폭염", List.of("폭염", "열사병", "온열"),
            // 연합뉴스 제목은 "주택서 불" 처럼 쓴다. 한 글자 핵심어는 홀로 쓰였을 때만 맞는다(NewsTitleFilter)
            "화재", List.of("화재", "발화", "불"),
            "산불", List.of("산불", "불"),
            "호우", List.of("호우", "폭우", "침수"),
            "풍랑", List.of("풍랑", "너울"),
            "홍수", List.of("홍수", "범람"));

    /** 표에 없는 유형은 유형 이름 하나 — 동의어를 추측하면 엉뚱한 기사가 걸린다. */
    public static List<String> of(String disasterType) {
        return SYNONYMS.getOrDefault(disasterType, List.of(disasterType));
    }
}
