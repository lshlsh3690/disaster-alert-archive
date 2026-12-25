package com.disaster.alert.alertapi.domain.disasteralert.model;

import com.disaster.alert.alertapi.domain.disasteralert.model.RegionAlertCounts.Region;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.disaster.alert.alertapi.domain.disasteralert.model.RegionCodeUnit.EMD;
import static com.disaster.alert.alertapi.domain.disasteralert.model.RegionCodeUnit.SIGUNGU;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("RegionAlertCounts 구역별 건수")
class RegionAlertCountsTest {

    private static final Region PAJU_GUNNAE = new Region("4148038000", "경기도 파주시 군내면");
    private static final Region GWANGJU = new Region("1200000000", "전남광주통합특별시");
    private static final Region GWANGSAN = new Region("1233000000", "전남광주통합특별시 광산구");
    private static final Region SONGJEONG = new Region("1233010100", "전남광주통합특별시 광산구 송정동");
    private static final Region DOSAN = new Region("1233010200", "전남광주통합특별시 광산구 도산동");
    private static final Region SUWON = new Region("4111000000", "경기도 수원시");
    private static final Region JANGAN = new Region("4111100000", "경기도 수원시 장안구");
    private static final Region GWONSEON = new Region("4111300000", "경기도 수원시 권선구");
    private static final Region PAJANG = new Region("4111112900", "경기도 수원시 장안구 파장동");
    private static final Region SERYU = new Region("4111312600", "경기도 수원시 권선구 세류동");
    private static final Region YEONGDONG = new Region("4374000000", "충청북도 영동군");
    private static final Region JEUNGPYEONG = new Region("4374500000", "충청북도 증평군");
    private static final Region SEJONG = new Region("3611000000", "세종특별자치시");
    private static final Region SEJONG_BANGOK = new Region("3611010100", "세종특별자치시 반곡동");

    @Test
    @DisplayName("시군구 전체 문자는 그 안의 모든 읍면동에 들어가고, 읍면동 코드를 함께 가진 문자는 한 번만 센다")
    void includesSigunguWideAlertsOnce() {
        // 지역별로 온 문자 번호
        Map<Region, Set<Long>> alertIds = Map.of(
                GWANGSAN, Set.of(1L),       // 광산구 전체 : 1번
                SONGJEONG, Set.of(1L, 2L)); // 송정동 : 1번(광산구 전체와 같은 문자), 2번
        // 지도에서 건수를 표시할 지역 : 송정동, 도산동, 서구 양동
        List<Region> regions = List.of(SONGJEONG, DOSAN,
                new Region("1224010100", "전남광주통합특별시 서구 양동"));

        // 호출 : 지역별 문자 번호를 읍면동 지도 기준의 (지역 코드, 건수) 로 센다
        Map<String, Long> counts = RegionAlertCounts.count(Map.of(), alertIds, regions, EMD);

        // 송정동 : 문자 1, 2 -> 2건 (1번은 광산구 전체와 송정동에 모두 있어도 한 번)
        assertThat(counts).containsEntry("12330101", 2L);
        // 도산동 : 광산구 전체에 온 1번 -> 1건
        assertThat(counts).containsEntry("12330102", 1L);
        // 광산구 전체 행 : 전체로 온 1번 -> 1건
        assertThat(counts).containsEntry("12330000", 1L);
        // 결과는 위 3개뿐 -> 서구 양동에는 건수가 없다
        assertThat(counts).hasSize(3);
    }

    @Test
    @DisplayName("리 코드로 온 문자는 그 면의 건수에 합친다")
    void mergesRiIntoMyeon() {
        // 지역별로 온 문자 번호
        Map<Region, Set<Long>> alertIds = Map.of(
                PAJU_GUNNAE, Set.of(1L),                                  // 군내면 : 1번
                new Region("4148038021", "경기도 파주시 군내면 백연리"), Set.of(2L)); // 군내면 백연리 : 2번
        // 지도에서 건수를 표시할 지역 : 군내면
        List<Region> regions = List.of(PAJU_GUNNAE);

        // 호출 : 지역별 문자 번호를 읍면동 지도 기준의 (지역 코드, 건수) 로 센다
        Map<String, Long> counts = RegionAlertCounts.count(Map.of(), alertIds, regions, EMD);

        // 군내면 : 면 문자 1 + 리 문자 2 -> 2건
        assertThat(counts).containsEntry("41480380", 2L);
        // 결과는 군내면뿐 -> 리(백연리) 행은 따로 없다
        assertThat(counts).hasSize(1);
    }

    @Test
    @DisplayName("구가 있는 시의 읍면동에는 시 전체와 구 전체가 들어가고, 구 전체 문자는 다른 구에 넣지 않는다")
    void includesCityWideAlertsInEmdOfCityWithGu() {
        // 지역별로 온 문자 번호
        Map<Region, Set<Long>> alertIds = Map.of(
                SUWON, Set.of(1L),       // 수원시 전체 : 1번
                JANGAN, Set.of(1L, 2L)); // 장안구 전체 : 1번, 2번
        // 지도에서 건수를 표시할 지역 : 파장동(장안구), 세류동(권선구)
        List<Region> regions = List.of(PAJANG, SERYU);

        // 호출 : 지역별 문자 번호를 읍면동 지도 기준의 (지역 코드, 건수) 로 센다
        Map<String, Long> counts = RegionAlertCounts.count(Map.of(), alertIds, regions, EMD);

        // 파장동(장안구) : 장안구 문자 1, 2 -> 2건
        assertThat(counts).containsEntry("41111129", 2L);
        // 세류동(권선구) : 장안구 문자 2 는 안 받고 수원시 전체 1 만 -> 1건
        assertThat(counts).containsEntry("41113126", 1L);
        // 장안구 전체 행 : 구 전체로 온 문자 1, 2 -> 2건
        assertThat(counts).containsEntry("41111000", 2L);
        // 수원시 전체 행 : 시 전체로 온 문자 1 -> 1건
        assertThat(counts).containsEntry("41110000", 1L);
        // 결과는 위 4개뿐
        assertThat(counts).hasSize(4);
    }

    @Test
    @DisplayName("구에는 시 전체 문자가 들어가고, 구가 있는 시의 행은 시 전체로 온 문자만 센다")
    void includesCityWideAlertsInGu() {
        // 지역별로 온 문자 번호
        Map<Region, Set<Long>> alertIds = Map.of(
                SUWON, Set.of(1L),                                   // 수원시 전체 : 1번
                PAJANG, Set.of(1L, 2L),                              // 파장동 : 1번, 2번
                new Region("4111010100", "경기도 수원시 교동"), Set.of(3L)); // 없어진 교동 : 3번
        // 지도에서 건수를 표시할 지역 : 수원시, 장안구, 권선구
        List<Region> regions = List.of(SUWON, JANGAN, GWONSEON);

        // 호출 : 지역별 문자 번호를 시군구 지도 기준의 (지역 코드, 건수) 로 센다
        Map<String, Long> counts = RegionAlertCounts.count(Map.of(), alertIds, regions, SIGUNGU);

        // 장안구 : 문자 1, 2 -> 2건
        assertThat(counts).containsEntry("41111", 2L);
        // 권선구 : 수원시 전체 1 -> 1건
        assertThat(counts).containsEntry("41113", 1L);
        // 수원시 행 : 시 전체 문자 1 만 -> 1건
        assertThat(counts).containsEntry("41110", 1L);
        // 결과는 위 3개뿐 -> 없어진 교동의 문자 3 은 어디에도 없다
        assertThat(counts).hasSize(3);
    }

    @Test
    @DisplayName("코드 앞 4자리가 같아도 구가 아니면 넣지 않는다: 영동군 전체 문자와 증평군")
    void ignoresNeighborSharingCodePrefix() {
        Map<Region, Set<Long>> alertIds = Map.of(YEONGDONG, Set.of(1L));

        // 호출 : 지역별 문자 id 를 시군구 지도 기준의 (지역 코드, 건수) 로 센다
        Map<String, Long> sigungu = RegionAlertCounts.count(Map.of(), alertIds, List.of(YEONGDONG, JEUNGPYEONG), SIGUNGU);
        // 영동군 : 영동군 전체 1 -> 1건
        assertThat(sigungu).containsEntry("43740", 1L);
        // 증평군은 코드 앞 4자리가 같아도 결과에 없다
        assertThat(sigungu).hasSize(1);

        // 호출 : 지역별 문자 id 를 읍면동 지도 기준의 (지역 코드, 건수) 로 센다
        Map<String, Long> emd = RegionAlertCounts.count(Map.of(), alertIds,
                List.of(new Region("4374025000", "충청북도 영동군 영동읍"), new Region("4374525000", "충청북도 증평군 증평읍")), EMD);
        // 영동읍 : 영동군 전체 1 -> 1건
        assertThat(emd).containsEntry("43740250", 1L);
        // 영동군 전체 행 : 1건
        assertThat(emd).containsEntry("43740000", 1L);
        // 결과는 위 2개뿐 -> 증평읍에는 퍼지지 않는다
        assertThat(emd).hasSize(2);
    }

    @Test
    @DisplayName("시군구 단계가 없는 세종은 시 전체 문자가 모든 읍면동에 들어간다")
    void includesSejongWideAlerts() {
        // 지역별로 온 문자 번호
        Map<Region, Set<Long>> alertIds = Map.of(
                SEJONG, Set.of(1L),         // 세종 전체 : 1번
                SEJONG_BANGOK, Set.of(2L)); // 세종 반곡동 : 2번

        // 호출 : 지역별 문자 id 를 읍면동 지도 기준의 (지역 코드, 건수) 로 센다
        Map<String, Long> emd = RegionAlertCounts.count(Map.of(), alertIds, List.of(SEJONG_BANGOK), EMD);
        // 반곡동 : 세종 전체 1 + 반곡동 2 -> 2건
        assertThat(emd).containsEntry("36110101", 2L);
        // 세종 전체 행 : 문자 1 -> 1건
        assertThat(emd).containsEntry("36110000", 1L);
        // 결과는 위 2개뿐
        assertThat(emd).hasSize(2);

        // 호출 : 지역별 문자 id 를 시군구 지도 기준의 (지역 코드, 건수) 로 센다
        Map<String, Long> sigungu = RegionAlertCounts.count(Map.of(), alertIds, List.of(SEJONG), SIGUNGU);
        // 세종 : 전체 1 + 반곡동 2 -> 2건
        assertThat(sigungu).containsEntry("36110", 2L);
        // 결과는 세종뿐
        assertThat(sigungu).hasSize(1);
    }

    @Test
    @DisplayName("시도 전체 문자는 구역에 넣지 않는다")
    void ignoresSidoWideAlerts() {
        // 지역별로 온 문자 번호
        Map<Region, Set<Long>> alertIds = Map.of(
                GWANGJU, Set.of(1L),    // 통합특별시 전체 : 1번
                SONGJEONG, Set.of(2L)); // 송정동 : 2번
        // 지도에서 건수를 표시할 지역 : 송정동, 도산동
        List<Region> regions = List.of(SONGJEONG, DOSAN);

        // 호출 : 지역별 문자 번호를 읍면동 지도 기준의 (지역 코드, 건수) 로 센다
        Map<String, Long> counts = RegionAlertCounts.count(Map.of(), alertIds, regions, EMD);

        // 송정동 : 자기 문자 2 만 -> 1건 (시도 전체 문자 1 은 안 받는다)
        assertThat(counts).containsEntry("12330101", 1L);
        // 도산동 : 시도 전체 문자 1 을 안 받으므로 결과에 없다
        assertThat(counts).doesNotContainKey("12330102");
    }

    @Test
    @DisplayName("지역 1개 문자의 건수는 여러 지역 문자의 건수에 더하고, 시군구 전체 건수는 그 안의 읍면동에 들어간다")
    void addsSingleRegionCounts() {
        // 지역이 1개뿐인 문자의 건수
        Map<Region, Long> singleCounts = Map.of(
                GWANGSAN, 2L,   // 광산구 전체 : 2건
                SONGJEONG, 3L); // 송정동 : 3건
        // 지역이 여러 개인 문자 번호
        Map<Region, Set<Long>> alertIds = Map.of(
                GWANGSAN, Set.of(1L),    // 광산구 전체 : 1번
                SONGJEONG, Set.of(1L));  // 송정동 : 1번(광산구 전체와 같은 문자)

        // 호출 : 건수와 문자 번호를 합쳐 읍면동 지도 기준의 (지역 코드, 건수) 로 센다
        Map<String, Long> counts = RegionAlertCounts.count(singleCounts, alertIds, List.of(SONGJEONG, DOSAN), EMD);

        // 송정동 : 송정동 3 + 광산구 전체 2 + 1번 -> 6건
        assertThat(counts).containsEntry("12330101", 6L);
        // 도산동 : 광산구 전체 2 + 1번 -> 3건
        assertThat(counts).containsEntry("12330102", 3L);
        // 광산구 전체 행 : 전체 2 + 1번 -> 3건
        assertThat(counts).containsEntry("12330000", 3L);
        // 결과는 위 3개뿐
        assertThat(counts).hasSize(3);
    }

    @Test
    @DisplayName("구역 목록에 없는 코드는 코드 앞자리가 같은 문자만 센다")
    void keepsOwnCountForCodesOutsideTheList() {
        // 지역별로 온 문자 번호
        Map<Region, Set<Long>> alertIds = Map.of(
                GWANGSAN, Set.of(1L),   // 광산구 전체 : 1번
                SONGJEONG, Set.of(2L)); // 송정동 : 2번
        // 지도에서 건수를 표시할 지역 : 없음 -> 다른 지역으로 퍼뜨리지 않는다
        List<Region> regions = List.of();

        // 호출 : 지역별 문자 번호를 읍면동 지도 기준의 (지역 코드, 건수) 로 센다
        Map<String, Long> counts = RegionAlertCounts.count(Map.of(), alertIds, regions, EMD);

        // 광산구 전체 행 : 문자 1 -> 1건
        assertThat(counts).containsEntry("12330000", 1L);
        // 송정동 : 문자 2 -> 1건
        assertThat(counts).containsEntry("12330101", 1L);
        // 결과는 위 2개뿐 -> 문자 1 이 송정동으로 퍼지지 않았다
        assertThat(counts).hasSize(2);
    }
}
