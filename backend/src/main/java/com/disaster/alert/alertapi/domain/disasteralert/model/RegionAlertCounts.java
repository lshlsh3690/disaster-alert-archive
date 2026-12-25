package com.disaster.alert.alertapi.domain.disasteralert.model;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * 지도 구역(시군구·읍면동)별 재난문자 건수를 세는 규칙. 시군구 전체로 온 문자는 그 안의 모든 구와 읍면동에 온 문자로 보고,
 * 한 구역에서 같은 문자는 한 번만 센다. 시도 전체로 온 문자는 어느 구역에도 넣지 않는다.
 *
 * <p>어느 지역이 어느 지역 안에 있는지는 코드가 아니라 공식 명칭으로 가린다. 증평군(43745)은 코드 앞 4자리가 영동군(43740)과
 * 같아 영동군의 구처럼 보이고, 지역 이름으로 거르는 알림 목록과 건수가 같아야 하기 때문이다.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class RegionAlertCounts {

    /**
     * 법정동 하나.
     *
     * <p>code : 법정동 10자리 코드 (4111100000)
     * <p>name : 법정동 공식 명칭 ("경기도 수원시 장안구")
     */
    public record Region(String code, String name) {
        /**
         * 시군구 전체를 가리키는 법정동인지 본다. 구가 있는 시 전체도 해당하고 시도 전체는 아니다.
         *
         * <p>(code) -> boolean
         * <p>예 : 4111000000(수원시), 4111100000(장안구) -> true / 4100000000(경기도), 4148038000(군내면) -> false
         */
        boolean isWholeSigungu() {
            return code.endsWith("00000") && !code.startsWith("000", 2); // 뒤 5자리가 0, 3~5번째 자리는 000 이 아님
        }
    }

    /**
     * 법정동별 문자를 구역별 건수로 바꾼다.
     *
     * <p>singleCounts : 지역이 1개뿐인 문자의 법정동별 건수 ({파장동=3}). 다른 지역과 겹치지 않아 DB 에서 센 값을 더하기만 한다
     * <p>alertIds : 지역이 여러 개인 문자의 법정동별 문자 id ({수원시=[1], 파장동=[2]})
     * <p>targets : 건수를 셀 현존 구역 ([수원시, 장안구, 권선구]). 여기에 없는 코드는 코드 앞자리가 같은 문자만 센다
     * <p>unit : 구역 코드 단위 (SIGUNGU)
     *
     * <p>(alertIds, targets, unit) -> {구역 코드=건수}
     * <p>예 : {수원시=[1], 파장동=[2]} -> {41110=1, 41111=2, 41113=1}
     */
    public static Map<String, Long> count(
            Map<Region, Long> singleCounts, Map<Region, Set<Long>> alertIds,
            Collection<Region> targets, RegionCodeUnit unit) {
        // targetNames : 건수를 셀 구역 이름 (["경기도 수원시 장안구"])
        Set<String> targetNames = targets.stream().map(Region::name).collect(Collectors.toSet());
        // idsByCode : 코드 앞자리별 문자 id ({41111=[2]})
        Map<String, Set<Long>> idsByCode = new HashMap<>();
        // idsWithin : 구역과 그 안의 법정동으로 온 문자 id ({"경기도 수원시 장안구"=[2]})
        Map<String, Set<Long>> idsWithin = new HashMap<>();
        // idsOfWhole : 시군구 전체로 온 문자 id ({"경기도 수원시"=[1]})
        Map<String, Set<Long>> idsOfWhole = new HashMap<>();

        // singleByCode, singleWithin, singleOfWhole : 지역 1개 문자의 건수, idsByCode 등과 같은 기준으로 더한다
        Map<String, Long> singleByCode = new HashMap<>();
        Map<String, Long> singleWithin = new HashMap<>();
        Map<String, Long> singleOfWhole = new HashMap<>();

        // 분류 : 법정동별 문자 id -> idsByCode, idsOfWhole, idsWithin
        alertIds.forEach((region, ids) -> {
            add(idsByCode, unit.prefixOf(region.code()), ids);
            if (region.isWholeSigungu()) {
                add(idsOfWhole, region.name(), ids);
            }
            namesCovering(region, targetNames).forEach(name -> add(idsWithin, name, ids));
        });
        // 분류 : 법정동별 건수 -> singleByCode, singleOfWhole, singleWithin
        singleCounts.forEach((region, count) -> {
            singleByCode.merge(unit.prefixOf(region.code()), count, Long::sum);
            if (region.isWholeSigungu()) {
                singleOfWhole.merge(region.name(), count, Long::sum);
            }
            namesCovering(region, targetNames).forEach(name -> singleWithin.merge(name, count, Long::sum));
        });

        // counts : 구역 코드별 건수. 먼저 코드 앞자리 기준으로 채운다 ({41111=1})
        Map<String, Long> counts = new HashMap<>(singleByCode);
        idsByCode.forEach((code, ids) -> counts.merge(code, (long) ids.size(), Long::sum));

        // citiesWithGu : 안에 구역이 있는 상위 이름. 구가 있는 시가 여기에 들어간다 ("경기도 수원시")
        Set<String> citiesWithGu = targets.stream()
                .flatMap(target -> containingNames(target.name()).stream()).collect(Collectors.toSet());

        // 구역별로 다시 세어 덮어쓴다
        for (Region target : targets) {
            Set<Long> ids = new HashSet<>(); // ids : 이 구역의 문자 id, Set 이라 같은 문자는 한 번 ([1, 2])
            long single = 0; // single : 이 구역에 더할 지역 1개 문자 건수
            if (citiesWithGu.contains(target.name())) {
                // 구가 있는 시 : 시 전체로 온 문자만 (수원시 -> [1])
                ids.addAll(idsOfWhole.getOrDefault(target.name(), Set.of()));
                single = singleOfWhole.getOrDefault(target.name(), 0L);
            } else {
                // 그 밖의 구역 : 자기와 하위 문자 + 감싸는 시군구 전체 문자 (장안구 -> [2] + [1])
                ids.addAll(idsWithin.getOrDefault(target.name(), Set.of()));
                single = singleWithin.getOrDefault(target.name(), 0L);
                for (String name : containingNames(target.name())) {
                    ids.addAll(idsOfWhole.getOrDefault(name, Set.of()));
                    single += singleOfWhole.getOrDefault(name, 0L);
                }
            }
            counts.put(unit.prefixOf(target.code()), single + ids.size());
        }
        counts.values().removeIf(count -> count == 0); // 0건 구역은 뺀다
        return counts;
    }

    /**
     * 그 지역의 문자가 들어가는 구역 이름을 모은다. 자기 자신과 감싸는 지역 중 구역인 것이다.
     *
     * <p>region : 법정동 (파장동)
     * <p>targetNames : 건수를 셀 구역 이름 (["경기도 수원시 장안구"])
     *
     * <p>(region, targetNames) -> [구역 이름]
     * <p>예 : 파장동 -> "경기도 수원시 장안구"
     */
    private static List<String> namesCovering(Region region, Set<String> targetNames) {
        // 자기 이름과 상위 이름 중 구역만 남긴다
        return Stream.concat(Stream.of(region.name()), containingNames(region.name()).stream())
                .filter(targetNames::contains)
                .toList();
    }

    /**
     * 그 지역을 감싸는 지역의 공식 명칭을 모두 모은다.
     *
     * <p>name : 법정동 공식 명칭 ("경기도 수원시 장안구 파장동")
     *
     * <p>name -> [상위 지역 명칭]
     * <p>예 : "경기도 수원시 장안구 파장동" -> "경기도", "경기도 수원시", "경기도 수원시 장안구"
     */
    public static List<String> containingNames(String name) {
        return IntStream.range(0, name.length())
                .filter(i -> name.charAt(i) == ' ')      // 빈칸 위치마다
                .mapToObj(i -> name.substring(0, i))     // 앞에서 그 위치까지 자른다
                .toList();
    }

    /**
     * 키의 문자 id 묶음에 ids 를 합친다.
     *
     * <p>idsByKey : 키별 문자 id ({41111=[1]})
     * <p>key : 합칠 키 (41111)
     * <p>ids : 더할 문자 id ([2])
     *
     * <p>{41111=[1]} -> {41111=[1, 2]}
     */
    private static void add(Map<String, Set<Long>> idsByKey, String key, Set<Long> ids) {
        idsByKey.computeIfAbsent(key, k -> new HashSet<>()).addAll(ids);
    }
}
