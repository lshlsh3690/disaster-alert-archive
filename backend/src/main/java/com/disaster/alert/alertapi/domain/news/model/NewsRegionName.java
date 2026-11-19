package com.disaster.alert.alertapi.domain.news.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 사건 대표 지역명에서 만든 검색용 이름과 제목 대조용 별칭(FR-003a, research R5).
 *
 * <p>뉴스 제목은 "경상북도 청도군"이 아니라 "청도"·"청도군"으로 쓰므로, 시군구가 있으면 시군구를,
 * 없으면 시도 약칭을 검색 이름으로 쓴다. 별칭은 제목 대조에 쓰는 원래 이름과 줄인 이름이다.
 *
 * @param query   검색에 쓸 지역 이름 하나
 * @param aliases 제목 대조에 쓸 별칭 목록(중복 없음)
 * @param requiredAliases 제목에 이 중 하나가 반드시 있어야 하는 별칭(시도 이름 등). 비어 있으면 조건 없음
 */
// Red 단계 뼈대 — requiredAliases 는 Green 에서 채운다
public record NewsRegionName(String query, List<String> aliases, List<String> requiredAliases) {

    /** 시도 전체 이름 → 기사에서 흔히 쓰는 약칭. 표에 없으면 약칭 없이 원래 이름을 쓴다. */
    private static final Map<String, String> SIDO_ABBREVIATION = Map.ofEntries(
            Map.entry("서울특별시", "서울"), Map.entry("부산광역시", "부산"), Map.entry("대구광역시", "대구"),
            Map.entry("인천광역시", "인천"), Map.entry("광주광역시", "광주"), Map.entry("대전광역시", "대전"),
            Map.entry("울산광역시", "울산"), Map.entry("세종특별자치시", "세종"), Map.entry("경기도", "경기"),
            Map.entry("강원특별자치도", "강원"), Map.entry("충청북도", "충북"), Map.entry("충청남도", "충남"),
            Map.entry("전북특별자치도", "전북"), Map.entry("전라남도", "전남"), Map.entry("경상북도", "경북"),
            Map.entry("경상남도", "경남"), Map.entry("제주특별자치도", "제주"),
            Map.entry("전남광주통합특별시", "전남광주"));

    public static NewsRegionName of(String primaryRegionName) {
        // 1) 공백으로 나눠 첫 토큰은 시도, 둘째 토큰이 있으면 시군구로 본다
        String[] tokens = primaryRegionName.trim().split("\\s+");
        if (tokens.length >= 2) {
            // 2) 시군구가 있으면 시군구로 검색한다 — 기사는 시도를 생략하고 "청도"처럼 쓴다
            return build(tokens[1], stripSigunguSuffix(tokens[1]));
        }
        // 3) 시군구가 없으면 시도 약칭으로 검색한다. 표에 없는 이름이면 원래 이름 그대로 쓴다
        String sido = tokens[0];
        return build(sido, SIDO_ABBREVIATION.getOrDefault(sido, sido));
    }

    /** "청도군" → "청도". 두 글자 이름("중구" 등)은 떼면 한 글자만 남아 오탐이 크므로 그대로 둔다. */
    private static String stripSigunguSuffix(String name) {
        boolean hasSuffix = name.endsWith("시") || name.endsWith("군") || name.endsWith("구");
        return name.length() >= 3 && hasSuffix ? name.substring(0, name.length() - 1) : name;
    }

    private static NewsRegionName build(String original, String shortName) {
        List<String> aliases = new ArrayList<>();
        aliases.add(original);
        if (!shortName.equals(original)) {
            aliases.add(shortName);
        }
        return new NewsRegionName(shortName, List.copyOf(aliases), List.of());
    }
}
