package com.disaster.alert.alertapi.domain.disasteralert.repository;

import com.disaster.alert.alertapi.domain.disasteralert.dto.AlertSearchRequest;
import com.disaster.alert.alertapi.domain.disasteralert.dto.DisasterAlertStatResponse;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterLevel;
import com.disaster.alert.alertapi.domain.disasteralert.model.RegionCodeUnit;
import com.disaster.alert.alertapi.domain.legaldistrict.model.LegalDistrict;
import com.disaster.alert.alertapi.domain.legaldistrict.repository.LegalDistrictRepository;
import com.disaster.alert.alertapi.global.testsupport.IntegrationTest;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 대시보드 지도용 코드 기준 통계({@code getStatsByRegionCode})를 실제 DB로 검증한다.
 *
 * <p>기존 데이터와 섞이지 않도록 1999년 날짜로만 저장·조회하고, 모든 데이터는 테스트 트랜잭션과 함께 롤백된다.
 * 1월은 여러 지역이 섞인 공통 데이터이고, 3월은 각 테스트가 직접 저장한 문자만 있다.
 * 법정동 코드는 legal_district 시드에 있는 값을 쓴다(FK).
 */
@IntegrationTest
@Transactional
class RegionCodeStatsRepositoryTest {

    private static final LocalDate START = LocalDate.of(1999, 1, 1);
    private static final LocalDate END = LocalDate.of(1999, 1, 31);

    // 광산구(구 전체/시도 전체/하위 동). 광산구에 없는 구조만 : 수원시(구가 있는 시), 강화읍(리), 파주시(폐지 면)
    private static final String GWANGJU_SIDO = "1200000000";
    private static final String GWANGSAN = "1233000000";
    private static final String GWANGSAN_SONGJEONG = "1233010100";
    private static final String GWANGSAN_DOSAN = "1233010200";
    private static final String SUWON_SI = "4111000000";
    private static final String SUWON_JANGAN_PAJANG = "4111112900";
    private static final String GANGHWA_RI_SINMUN = "2871025021";
    private static final String GANGHWA_RI_GWANCHEONG = "2871025022";
    private static final String SUWON_JANGAN = "4111100000";
    private static final String PAJU_SI = "4148000000";

    @Autowired
    private DisasterAlertRepository disasterAlertRepository;
    @Autowired
    private LegalDistrictRepository legalDistrictRepository;

    private long sn = 990_000_000L;

    @BeforeEach
    void 데이터_준비() {
        // 광산구 송정동+도산동 (같은 구의 동 2개를 한 알림이 가리킴)
        save(LocalDateTime.of(1999, 1, 10, 9, 0), GWANGSAN_SONGJEONG, GWANGSAN_DOSAN);
        // 광산구 전체 — 동까지 특정되지 않음
        save(LocalDateTime.of(1999, 1, 11, 9, 0), GWANGSAN);
        // 통합특별시 전체(시도 전체 코드) — 시군구/읍면동 어디에도 귀속 불가
        save(LocalDateTime.of(1999, 1, 12, 9, 0), GWANGJU_SIDO);
        // 수원시 장안구 파장동 / 수원시 전체
        save(LocalDateTime.of(1999, 1, 13, 9, 0), SUWON_JANGAN_PAJANG);
        save(LocalDateTime.of(1999, 1, 14, 9, 0), SUWON_SI);
        // 강화읍의 리 두 곳(10자리) — 읍면동(8자리)으로 합산되고 알림은 1건으로 센다
        save(LocalDateTime.of(1999, 1, 15, 9, 0), GANGHWA_RI_SINMUN, GANGHWA_RI_GWANCHEONG);
        // 조회 기간 밖(2월) — 집계에서 빠져야 한다
        save(LocalDateTime.of(1999, 2, 15, 9, 0), GWANGSAN_SONGJEONG);
        disasterAlertRepository.flush();
    }

    @Test
    void 시군구_단위는_구에_시_전체_문자를_더하고_시_전체_행을_따로_내려주며_시도_전체는_제외한다() {
        // 호출 : 1월 공통 데이터의 시군구 지도 건수를 DB 에서 센다
        Map<String, Long> counts = counts(RegionCodeUnit.SIGUNGU);

        // 광산구: 송정동+도산동 알림(1건, distinct) + 광산구 전체 알림(1건)
        assertEquals(2L, counts.get("12330"));
        // 구가 있는 시: 수원시 전체 문자가 네 구에 모두 들어가고, 파장동 문자는 장안구에만 들어간다
        assertEquals(2L, counts.get("41111"), "장안구: 파장동 1건 + 수원시 전체 1건");
        assertEquals(1L, counts.get("41113"), "권선구: 수원시 전체 1건");
        assertEquals(1L, counts.get("41115"), "팔달구: 수원시 전체 1건");
        assertEquals(1L, counts.get("41117"), "영통구: 수원시 전체 1건");
        assertEquals(1L, counts.get("41110"), "수원시 전체 행은 전체로 온 문자만 센다");
        // 강화군: 리 두 곳을 가리킨 알림 1건
        assertEquals(1L, counts.get("28710"));
        // 통합특별시 전체(시도 코드)는 어느 시군구에도 귀속되지 않는다. 기간 밖(2월) 알림도 빠진다.
        assertEquals(7, counts.size(), "광산·강화·수원시 전체와 수원시의 구 4곳뿐이어야 한다: " + counts);
    }

    @Test
    void 시군구_단위에서_한_문자가_시_전체와_구와_읍면동_코드를_함께_가져도_1건이다() {
        // 입력 : 문자 1건이 수원시 전체, 장안구, 파장동을 모두 가짐
        saveInMarch(SUWON_SI, SUWON_JANGAN, SUWON_JANGAN_PAJANG);

        // 호출 : 3월에 저장한 문자의 시군구 지도 건수를 DB 에서 센다
        Map<String, Long> counts = marchCounts(AlertSearchRequest.builder(), RegionCodeUnit.SIGUNGU);

        // 장안구 : 시·구·동 세 경로로 들어와도 1건
        assertEquals(1L, counts.get("41111"));
        // 권선구 : 수원시 전체 -> 1건
        assertEquals(1L, counts.get("41113"));
        // 팔달구 : 수원시 전체 -> 1건
        assertEquals(1L, counts.get("41115"));
        // 영통구 : 수원시 전체 -> 1건
        assertEquals(1L, counts.get("41117"));
        // 수원시 전체 행 : 1건
        assertEquals(1L, counts.get("41110"));
        // 결과는 위 5개뿐
        assertEquals(5, counts.size());
    }

    @Test
    void 시_코드_아래_남은_폐지_읍면동의_문자는_시_전체_문자로_세지_않는다() {
        saveInMarch("4159025300"); // 경기도 화성시 봉담읍(폐지). 지금은 효행구 봉담읍이고, 코드 앞 5자리가 화성시 전체와 같다

        // 없어진 동의 문자는 시 전체 문자가 아니다 -> 어느 구에도 건수 없음
        // 호출 : 3월에 저장한 문자의 시군구 지도 건수를 DB 에서 센다
        assertEquals(Map.of(), marchCounts(AlertSearchRequest.builder(), RegionCodeUnit.SIGUNGU));
    }

    @Test
    void 읍면동_단위는_자체_문자와_시군구_전체_문자를_합치고_전체_단위_행도_그대로_내려준다() {
        // 호출 : 1월 공통 데이터의 읍면동 지도 건수를 DB 에서 센다
        Map<String, Long> counts = counts(RegionCodeUnit.EMD);

        assertEquals(2L, counts.get("12330101"), "광산구 송정동: 자체 1건 + 광산구 전체 1건");
        assertEquals(2L, counts.get("12330102"), "광산구 도산동: 자체 1건 + 광산구 전체 1건");
        assertEquals(1L, counts.get("12330103"), "광산구 도호동: 광산구 전체 1건");
        assertEquals(2L, counts.get("41111129"), "수원시 장안구 파장동: 자체 1건 + 수원시 전체 1건");
        // 같은 읍의 리 두 곳을 가리킨 알림은 읍면동 한 곳에 1건으로 센다. 강화군 전체 문자는 없어 다른 면에는 행이 없다
        assertEquals(1L, counts.get("28710250"), "강화읍");
        assertEquals(1, counts.keySet().stream().filter(code -> code.startsWith("28710")).count(), "강화군은 강화읍만");
        // 전체 단위 행은 화면 툴팁의 "○○ 전체 단위 N건 포함"에 쓰므로 계속 내려준다
        assertEquals(1L, counts.get("12330000"), "광산구 전체");
        assertEquals(1L, counts.get("41110000"), "수원시 전체");
        // 통합특별시 전체(시도 전체 코드)는 어느 읍면동에도 더하지 않는다
        assertFalse(counts.keySet().stream().anyMatch(code -> code.startsWith("12") && !code.startsWith("12330")),
                "광산구 밖의 읍면동에는 행이 없어야 한다");
    }

    @Test
    void 시군구_전체_문자는_자체_문자가_없는_현존_읍면동_모두에_1건으로_들어간다() {
        // 입력 : "광산구 전체" 문자 1건
        saveInMarch(GWANGSAN);

        // 기대값 : 광산구의 동 모두 1건 + 광산구 전체 행 1건
        Map<String, Long> expected = existingEmdCodes("전남광주통합특별시 광산구 ").stream().collect(Collectors.toMap(c -> c, c -> 1L));
        assertEquals(1L, expected.get("12330101"), "광산구 송정동");
        expected.put("12330000", 1L);

        // 호출 : 3월에 저장한 문자의 읍면동 지도 건수를 DB 에서 센다
        assertEquals(expected, marchCounts(AlertSearchRequest.builder()));
    }

    @Test
    void 시군구_전체_문자는_폐지된_읍면동에는_들어가지_않는다() {
        // 입력 : "파주시 전체" 문자 1건 (광산구에는 폐지된 동이 없어 파주시를 쓴다)
        saveInMarch(PAJU_SI);

        // 호출 : 3월에 저장한 문자의 읍면동 지도 건수를 DB 에서 센다
        Map<String, Long> counts = marchCounts(AlertSearchRequest.builder());

        // 지금 있는 군내면은 1건, 폐지된 교하면은 없음
        assertEquals(1L, counts.get("41480380"), "파주시 군내면");
        assertNull(counts.get("41480330"), "파주시 교하면은 폐지됐다");
    }

    @Test
    void 한_문자가_전체_코드와_읍면동_코드를_함께_가져도_1건이다() {
        // 입력 : 시 전체와 동을 함께 가진 문자 (광산구 + 송정동, 수원시 + 장안구 + 파장동)
        saveInMarch(GWANGSAN, GWANGSAN_SONGJEONG);
        saveInMarch(SUWON_SI, SUWON_JANGAN, SUWON_JANGAN_PAJANG);

        // 호출 : 3월에 저장한 문자의 읍면동 지도 건수를 DB 에서 센다
        Map<String, Long> counts = marchCounts(AlertSearchRequest.builder());

        // 전체로도 동으로도 들어오지만 같은 문자라 1건
        assertEquals(1L, counts.get("12330101"), "광산구 송정동");
        assertEquals(1L, counts.get("41111129"), "수원시 장안구 파장동");
    }

    @Test
    void 구가_있는_시의_전체_문자는_모든_구의_읍면동에_들어가고_구_전체_문자는_그_구에만_들어간다() {
        // 입력 : 수원시 전체 1건, 장안구 전체 1건
        saveInMarch(SUWON_SI);
        saveInMarch(SUWON_JANGAN);

        // 기대값 : 장안구(41111) 동은 2건, 다른 구의 동은 1건
        Map<String, Long> expected = existingEmdCodes("경기도 수원시 ").stream()
                .collect(Collectors.toMap(c -> c, c -> c.startsWith("41111") ? 2L : 1L));
        assertEquals(Set.of("41111", "41113", "41115", "41117"),
                expected.keySet().stream().map(c -> c.substring(0, 5)).collect(Collectors.toSet()), "수원시의 구 4곳");
        // 수원시 전체 행 1건, 장안구 전체 행 1건
        expected.put("41110000", 1L);
        expected.put("41111000", 1L);

        // 호출 : 3월에 저장한 문자의 읍면동 지도 건수를 DB 에서 센다
        assertEquals(expected, marchCounts(AlertSearchRequest.builder()));
    }

    @Test
    void 코드_앞자리만_같은_다른_군의_전체_문자는_넣지_않는다() {
        saveInMarch("4374000000"); // 충청북도 영동군 전체. 증평군(43745)과 앞 4자리가 같지만 증평군은 영동군의 구가 아니다

        // 호출 : 3월에 저장한 문자의 읍면동 지도 건수를 DB 에서 센다
        Map<String, Long> counts = marchCounts(AlertSearchRequest.builder());

        // 영동군 전체 문자 -> 영동읍 1건, 증평읍은 건수 없음
        assertEquals(1L, counts.get("43740250"), "영동군 영동읍");
        assertNull(counts.get("43745250"), "증평군 증평읍");
    }

    @Test
    void 시도_전체_문자만_있으면_어느_읍면동에도_행이_없다() {
        saveInMarch(GWANGJU_SIDO);

        // 통합특별시 전체 문자 1건 -> 읍면동 건수는 하나도 생기지 않음
        // 호출 : 3월에 저장한 문자의 읍면동 지도 건수를 DB 에서 센다
        assertEquals(Map.of(), marchCounts(AlertSearchRequest.builder()));
    }

    @Test
    void 지역_필터가_있으면_그_필터에_맞는_코드의_문자만_세고_필터_밖_읍면동에는_행이_없다() {
        saveInMarch(SUWON_SI, SUWON_JANGAN_PAJANG);
        saveInMarch(SUWON_JANGAN);
        saveInMarch(GWANGSAN);

        // 시 이름: 그 시의 전체 코드와 읍면동 코드가 모두 필터에 맞는다
        // 호출 : 3월에 저장한 문자 (지역 검색 적용)의 읍면동 지도 건수를 DB 에서 센다
        Map<String, Long> suwon = marchCounts(AlertSearchRequest.builder().region("경기도 수원시"));
        assertEquals(2L, suwon.get("41111129"), "수원시 장안구 파장동");
        assertEquals(1L, suwon.get("41113126"), "수원시 권선구 세류동: 수원시 전체 1건");
        assertFalse(suwon.keySet().stream().anyMatch(code -> code.startsWith("12330")), "광산구는 필터 밖");

        // 구 이름: 구 밖에는 행이 생기지 않고(수원시 전체 안내 행만 남는다), 구 안의 값은 필터가 없을 때와 같다
        // 호출 : 3월에 저장한 문자의 읍면동 지도 건수를 DB 에서 센다
        Map<String, Long> all = marchCounts(AlertSearchRequest.builder());
        // 호출 : 3월에 저장한 문자 (지역 검색 적용)의 읍면동 지도 건수를 DB 에서 센다
        Map<String, Long> jangan = marchCounts(AlertSearchRequest.builder().region("경기도 수원시 장안구"));
        Map<String, Long> expected = all.entrySet().stream()
                .filter(e -> e.getKey().startsWith("41111") || e.getKey().equals("41110000"))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        assertEquals(2L, expected.get("41111130"), "정자동: 장안구 전체 1건 + 수원시 전체 1건");
        assertEquals(expected, jangan);
        // 호출 : 3월에 저장한 문자 (지역 검색 적용)의 시군구 지도 건수를 DB 에서 센다
        Map<String, Long> janganSigungu = marchCounts(AlertSearchRequest.builder().region("경기도 수원시 장안구"), RegionCodeUnit.SIGUNGU);
        // 장안구 : 2건
        assertEquals(2L, janganSigungu.get("41111"));
        // 수원시 전체 행 : 1건
        assertEquals(1L, janganSigungu.get("41110"));
        // 결과는 위 2개뿐 -> 다른 구는 없다
        assertEquals(2, janganSigungu.size());

        // 법정동 코드 필터는 코드가 똑같은 지역만 뜻하므로 전체 단위 행만 남는다
        // 호출 : 3월에 저장한 문자 (지역 검색 적용)의 읍면동 지도 건수를 DB 에서 센다
        assertEquals(Map.of("12330000", 1L), marchCounts(AlertSearchRequest.builder().districtCode(GWANGSAN)));
        // 호출 : 3월에 저장한 문자 (지역 검색 적용)의 읍면동 지도 건수를 DB 에서 센다
        assertEquals(Map.of("41111129", 1L), marchCounts(AlertSearchRequest.builder().districtCode(SUWON_JANGAN_PAJANG)));
        assertEquals(Map.of("41111", 1L),
                // 호출 : 3월에 저장한 문자 (지역 검색 적용)의 시군구 지도 건수를 DB 에서 센다
                marchCounts(AlertSearchRequest.builder().districtCode(SUWON_JANGAN_PAJANG), RegionCodeUnit.SIGUNGU));
    }

    @Test
    void 기간_밖_알림은_집계하지_않는다() {
        AlertSearchRequest februaryOnly = AlertSearchRequest.builder()
                .startDate(LocalDate.of(1999, 2, 1)).endDate(LocalDate.of(1999, 2, 28)).build();

        // 호출 : 2월만 조회해 읍면동 지도 건수를 DB 에서 센다
        Map<String, Long> counts = disasterAlertRepository.getStatsByRegionCode(februaryOnly, RegionCodeUnit.EMD)
                .stream().collect(Collectors.toMap(
                        DisasterAlertStatResponse.RegionCodeStat::getCode,
                        DisasterAlertStatResponse.RegionCodeStat::getCount));

        // 2월에 저장한 문자는 송정동 1건뿐 -> 1월 데이터는 안 섞임
        assertEquals(Map.of("12330101", 1L), counts);
    }

    private Map<String, Long> counts(RegionCodeUnit unit) {
        AlertSearchRequest january = AlertSearchRequest.builder().startDate(START).endDate(END).build();
        return disasterAlertRepository.getStatsByRegionCode(january, unit).stream()
                .collect(Collectors.toMap(
                        DisasterAlertStatResponse.RegionCodeStat::getCode,
                        DisasterAlertStatResponse.RegionCodeStat::getCount,
                        Long::sum, java.util.LinkedHashMap::new));
    }

    private void saveInMarch(String... districtCodes) {
        save(LocalDateTime.of(1999, 3, 10, 9, 0), districtCodes);
        disasterAlertRepository.flush();
    }

    /** 3월에 저장한 문자의 읍면동 단위 건수 */
    private Map<String, Long> marchCounts(AlertSearchRequest.AlertSearchRequestBuilder filter) {
        return marchCounts(filter, RegionCodeUnit.EMD);
    }

    private Map<String, Long> marchCounts(AlertSearchRequest.AlertSearchRequestBuilder filter, RegionCodeUnit unit) {
        AlertSearchRequest march = filter.startDate(LocalDate.of(1999, 3, 1)).endDate(LocalDate.of(1999, 3, 31)).build();
        return disasterAlertRepository.getStatsByRegionCode(march, unit).stream()
                .collect(Collectors.toMap(
                        DisasterAlertStatResponse.RegionCodeStat::getCode,
                        DisasterAlertStatResponse.RegionCodeStat::getCount));
    }

    /**
     * 이름이 주어진 말로 시작하는 현존 읍면동의 8자리 코드. 폐지된 곳과 리는 뺀다.
     * <p>예: "전남광주통합특별시 광산구 " → 12330101(송정동), 12330102(도산동), …
     */
    private Set<String> existingEmdCodes(String namePrefix) {
        return legalDistrictRepository.findByIsActiveTrue().stream()
                .filter(d -> d.getName().startsWith(namePrefix))
                .map(LegalDistrict::getCode)
                .filter(code -> code.endsWith("00") && !code.endsWith("00000"))
                .map(code -> code.substring(0, 8))
                .collect(Collectors.toSet());
    }

    private void save(LocalDateTime createdAt, String... districtCodes) {
        DisasterAlert alert = DisasterAlert.builder()
                .sn(sn++)
                .message("코드 기준 통계 테스트")
                .createdAt(createdAt)
                .emergencyLevel(DisasterLevel.LEVEL_1)
                .disasterType("테스트")
                .modifiedDate(createdAt)
                .originalRegion("테스트")
                .build();
        for (String code : districtCodes) {
            alert.addRegionCode(code);
        }
        disasterAlertRepository.save(alert);
    }
}
