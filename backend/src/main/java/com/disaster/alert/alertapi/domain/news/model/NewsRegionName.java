package com.disaster.alert.alertapi.domain.news.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 사건 대표 지역명에서 만든 검색용 이름과 제목 대조용 별칭(FR-003a, research R5).
 *
 * <p>뉴스 제목은 "경상북도 청도군"이 아니라 "청도"·"청도군"으로 쓰므로, 시군구가 있으면 시군구를,
 * 없으면 시도 약칭을 검색 이름으로 쓴다. 별칭은 제목 대조에 쓰는 원래 이름과 줄인 이름이다.
 * 여러 시도에 같은 이름이 있는 시군구("중구" 등)는 시도 약칭을 검색어에 붙이고 제목에도 시도가 있어야 한다.
 *
 * @param query           검색에 쓸 지역 이름
 * @param aliases         제목 대조에 쓸 별칭 목록(중복 없음)
 * @param requiredAliases 제목에 이 중 하나가 반드시 있어야 하는 별칭(시도 이름 등). 비어 있으면 조건 없음
 * @param excludedAliases 제목에 이 중 하나라도 있으면 통째로 버리는 이름(동명이지만 확실히 다른 지역).
 *                        비어 있으면 조건 없음
 */
public record NewsRegionName(String query, List<String> aliases, List<String> requiredAliases,
                              List<String> excludedAliases) {

    /** 시도 전체 이름 → 기사에서 흔히 쓰는 약칭. 표에 없으면 약칭 없이 원래 이름을 쓴다. */
    private static final Map<String, String> SIDO_ABBREVIATION = Map.ofEntries(
            Map.entry("서울특별시", "서울"), Map.entry("부산광역시", "부산"), Map.entry("대구광역시", "대구"),
            Map.entry("인천광역시", "인천"), Map.entry("광주광역시", "광주"), Map.entry("대전광역시", "대전"),
            Map.entry("울산광역시", "울산"), Map.entry("세종특별자치시", "세종"), Map.entry("경기도", "경기"),
            Map.entry("강원특별자치도", "강원"), Map.entry("충청북도", "충북"), Map.entry("충청남도", "충남"),
            Map.entry("전북특별자치도", "전북"), Map.entry("전라남도", "전남"), Map.entry("경상북도", "경북"),
            Map.entry("경상남도", "경남"), Map.entry("제주특별자치도", "제주"),
            Map.entry("전남광주통합특별시", "전남광주"));

    /**
     * 여러 시도에 같은 이름이 있는 시군구. 2026-11-19 활성 법정동에서 시도가 둘 이상인 시군구를 조회한 결과이고,
     * 경기 광주시는 줄이면 "광주"가 되어 옛 광주광역시 기사와 겹치므로 함께 넣었다.
     */
    private static final Set<String> AMBIGUOUS_SIGUNGU =
            Set.of("중구", "동구", "서구", "남구", "북구", "강서구", "고성군", "광주시");

    /** 전남광주통합특별시(2026-07 통합) 소속 구는 기사에서 옛 이름 그대로 "광주 동구"처럼 쓴다. */
    private static final String MERGED_SIDO = "전남광주통합특별시";

    public static NewsRegionName of(String primaryRegionName) {
        // 1) 공백으로 나눠 첫 토큰은 시도, 둘째 토큰이 있으면 시군구로 본다
        String[] tokens = primaryRegionName.trim().split("\\s+");
        String sido = tokens[0];
        String sidoShort = SIDO_ABBREVIATION.getOrDefault(sido, sido);
        if (tokens.length < 2) {
            // 2) 시군구가 없으면 시도 약칭으로 검색한다. 표에 없는 이름이면 원래 이름 그대로 쓴다.
            //    통합 시도(전남광주)는 기사가 옛 이름을 쓰므로 "광주"로 검색한다(시군구 분기와 같은 이유,
            //    60행 참고) — 다만 통합 전 두 지역(광주·전남) 중 어느 쪽 사건인지 구분할 정보가 시도
            //    한 토큰만으로는 없어 "전남" 쪽 기사는 검색 단계에서 놓칠 수 있다(별칭에는 넣어 둬서
            //    제목에 "전남"이 있으면 걸러지지는 않게 한다 — 검색 재현율의 한계이지 정확도 문제는 아니다).
            //    다만 "광주" 하나만으로는 경기도 광주시(별개 지자체, "경기 광주시"로 쓰임)와 겹친다 —
            //    "경기 광주"류 지명 구절이 제목에 있으면 그쪽으로 보고 통째로 버린다. 배제 검사는 핵심어와
            //    같은 순수 부분 문자열이라, 단독 "경기"(운동 경기·경기 침체 등 일반 명사)로 좁혔다간
            //    "광주 폭우에 야구 경기 취소" 같은 정상 기사까지 버리는 회귀가 난다(code-reviewer 재검토).
            if (MERGED_SIDO.equals(sido)) {
                return new NewsRegionName("광주", List.of(sido, "전남광주", "광주", "전남"), List.of(),
                        List.of("경기 광주", "경기도 광주", "경기광주"));
            }
            return build(sido, sidoShort, sidoShort, List.of());
        }
        // 3) 시군구가 있으면 시군구로 검색한다 — 기사는 시도를 생략하고 "청도"처럼 쓴다
        String sigungu = tokens[1];
        String sigunguShort = stripSigunguSuffix(sigungu);
        if (!AMBIGUOUS_SIGUNGU.contains(sigungu)) {
            return build(sigungu, sigunguShort, sigunguShort, List.of());
        }
        // 4) 다른 시도에도 있는 이름이면 시도 이름을 붙여 검색하고, 제목에도 시도가 있어야 남긴다.
        //    검색어 접두어는 기사가 실제로 쓰는 이름 기준이다 — 통합 시도(전남광주)는 기사가 옛 이름
        //    "광주"를 그대로 쓰므로, 검색어에 "전남광주"를 붙이면 그 기사들이 출처 단계에서부터 안 걸린다
        //    (제목 대조용 requiredAliases 에만 옛 이름을 넣는 것으로는 부족하다).
        String queryPrefix = MERGED_SIDO.equals(sido) ? "광주" : sidoShort;
        // "경기" 는 운동 경기도 뜻하므로 시군구와 붙어 있을 때만 시도로 본다
        List<String> required = "경기".equals(sidoShort)
                ? List.of(sido, "경기 " + sigunguShort, "경기" + sigunguShort, "[경기]", "경기 남부", "경기남부", "경기 북부")
                : requiredSido(sido, sidoShort);
        return build(sigungu, sigunguShort, queryPrefix + " " + sigunguShort, required);
    }

    /** 제목에서 시도를 알아볼 이름들 — 정식 이름과 약칭, 통합 시도는 옛 광주·전남 이름도. */
    private static List<String> requiredSido(String sido, String sidoShort) {
        List<String> names = new ArrayList<>(List.of(sido));
        if (!sidoShort.equals(sido)) {
            names.add(sidoShort);
        }
        if (MERGED_SIDO.equals(sido)) {
            names.addAll(List.of("광주", "전남"));
        }
        return List.copyOf(names);
    }

    /** "청도군" → "청도". 두 글자 이름("중구" 등)은 떼면 한 글자만 남아 오탐이 크므로 그대로 둔다. */
    private static String stripSigunguSuffix(String name) {
        boolean hasSuffix = name.endsWith("시") || name.endsWith("군") || name.endsWith("구");
        return name.length() >= 3 && hasSuffix ? name.substring(0, name.length() - 1) : name;
    }

    private static NewsRegionName build(String original, String shortName, String query, List<String> required) {
        List<String> aliases = new ArrayList<>();
        aliases.add(original);
        if (!shortName.equals(original)) {
            aliases.add(shortName);
        }
        return new NewsRegionName(query, List.copyOf(aliases), required, List.of());
    }
}
