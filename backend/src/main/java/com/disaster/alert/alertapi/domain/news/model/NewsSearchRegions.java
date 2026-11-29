package com.disaster.alert.alertapi.domain.news.model;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 기사를 찾을 지역을 고른다: 대표 지역 + 문자가 많이 간 시군구, 합쳐서 {@value #MAX_REGIONS}곳까지.
 *
 * <p>대표 지역은 첫 알림에서 정한 뒤 바뀌지 않아, 번진 사건(산불·호우·탈출 동물)의 새 지역 기사가 빠졌다.
 * 전부 넣지 않는 이유는 수십 개 시군구에 걸친 사건이 있어 검색어가 길어지고 무관한 기사가 늘기 때문이다.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class NewsSearchRegions {

    static final int MAX_REGIONS = 3;

    /**
     * @param primaryRegionName  사건 대표 지역명
     * @param regionNamesByAlert 알림마다의 지역명 목록, 발령순(같은 알림 수면 먼저 나온 곳이 앞선다)
     * @return 검색할 지역명. 첫 원소는 항상 대표 지역
     */
    public static List<String> select(String primaryRegionName, List<List<String>> regionNamesByAlert) {
        String[] primary = primaryRegionName.trim().split("\\s+");
        // 대표 지역이 시도 전체면 그 시도 안 시군구는 이미 포함돼 있다
        boolean primaryIsSido = primary.length == 1;
        String primaryKey = primaryIsSido ? primary[0] : primary[0] + " " + primary[1];

        Map<String, Integer> alertCounts = new LinkedHashMap<>();
        for (List<String> names : regionNamesByAlert) {
            names.stream()
                    .map(name -> name.trim().split("\\s+"))
                    // 시도만 적힌 지역(시도 전체 발령)은 검색 지역을 늘릴 근거가 못 된다
                    .filter(tokens -> tokens.length >= 2)
                    .filter(tokens -> !(primaryIsSido && tokens[0].equals(primary[0])))
                    .map(tokens -> tokens[0] + " " + tokens[1])
                    .filter(key -> !key.equals(primaryKey))
                    .distinct()
                    .forEach(key -> alertCounts.merge(key, 1, Integer::sum));
        }

        Stream<String> extras = alertCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .map(Map.Entry::getKey);
        return Stream.concat(Stream.of(primaryRegionName), extras).limit(MAX_REGIONS).toList();
    }
}
