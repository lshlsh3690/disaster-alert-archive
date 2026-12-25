package com.disaster.alert.alertapi.domain.disasteralert.repository;

import com.disaster.alert.alertapi.domain.disasteralert.dto.AlertSearchRequest;
import com.disaster.alert.alertapi.domain.disasteralert.dto.DisasterAlertStatResponse.RegionCodeStat;
import com.disaster.alert.alertapi.domain.disasteralert.dto.DisasterAlertStatResponse.RegionStat;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterLevel;
import com.disaster.alert.alertapi.domain.disasteralert.model.RegionCodeUnit;
import com.disaster.alert.alertapi.global.testsupport.IntegrationTest;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 지역으로 거른 알림 목록이 지도 건수와 같은 문자를 찾는지 실제 DB로 검증한다. 지도에서 구역을 누르면 그 구역의 공식 명칭으로 목록을 연다.
 * 기존 데이터와 섞이지 않도록 1999년 4월로만 저장·조회하고 테스트 트랜잭션과 함께 롤백한다.
 */
@IntegrationTest
@Transactional
@DisplayName("지역 검색과 지도 건수")
class RegionSearchRepositoryTest {

    @Autowired
    private DisasterAlertRepository disasterAlertRepository;

    @Autowired
    private EntityManager entityManager;

    private long sn = 991_000_000L;

    @BeforeEach
    void saveAlerts() {
        save("4100000000");               // 경기도 전체
        save("4111000000");               // 수원시 전체
        save("4111100000", "4111112900"); // 수원시 장안구 전체 + 파장동
        save("4111112900");               // 파장동
        save("4159000000");               // 화성시 전체
        save("1233000000");               // 광산구 전체
        save("4374000000");               // 영동군 전체
        save("4374500000");               // 증평군 전체
        save("3611000000");               // 세종 전체
        save("3611010100");               // 세종 반곡동
        save("1156000000");               // 영등포구 전체
        save("1156011700");               // 당산동
        save("1156011100");               // 당산동1가
        disasterAlertRepository.flush();
        entityManager.clear(); // 저장한 엔티티에는 법정동이 채워지지 않아, 목록이 DB 에서 다시 읽게 한다
    }

    @ParameterizedTest(name = "{2} → {3}건")
    @CsvSource({
            "SIGUNGU, 41111, 경기도 수원시 장안구, 3",
            "SIGUNGU, 41113, 경기도 수원시 권선구, 1",
            "SIGUNGU, 41591, 경기도 화성시 만세구, 1",
            "SIGUNGU, 12330, 전남광주통합특별시 광산구, 1",
            "SIGUNGU, 43745, 충청북도 증평군, 1",
            "SIGUNGU, 36110, 세종특별자치시, 2",
            "EMD, 41111129, 경기도 수원시 장안구 파장동, 3",
            "EMD, 41111130, 경기도 수원시 장안구 정자동, 2",
            "EMD, 41593250, 경기도 화성시 효행구 봉담읍, 1",
            "EMD, 12330101, 전남광주통합특별시 광산구 송정동, 1",
            "EMD, 43745250, 충청북도 증평군 증평읍, 1",
            "EMD, 36110101, 세종특별자치시 반곡동, 2",
            "EMD, 36110102, 세종특별자치시 소담동, 1",
            "EMD, 11560117, 서울특별시 영등포구 당산동, 2",
            "EMD, 11560111, 서울특별시 영등포구 당산동1가, 2",
    })
    @DisplayName("지도에서 누른 구역의 목록·총건수·시도 통계는 지도 건수와 같다")
    void listMatchesMap(RegionCodeUnit unit, String code, String name, long expected) {
        AlertSearchRequest region = april().region(name).build();

        // 지도 : 검색 없이 본 건수, 지역 검색한 지도 : 같은 건수여야 한다
        assertThat(mapCount(april().build(), unit, code)).as("지도").isEqualTo(expected);
        // 호출 : 같은 지역 이름으로 검색한 지도의 건수를 센다
        assertThat(mapCount(region, unit, code)).as("같은 지역으로 거른 지도").isEqualTo(expected);
        // 지역 이름으로 검색한 목록·총건수·시도 통계도 지도 건수와 같아야 한다
        assertThat(disasterAlertRepository.searchCombined(region, "OFFICIAL", PageRequest.of(0, 1)).getTotalElements())
                .as("목록").isEqualTo(expected);
        // 호출 : 지역 이름으로 검색한 총건수를 센다
        assertThat(disasterAlertRepository.countAlerts(region)).as("총건수").isEqualTo(expected);
        // 호출 : 지역 이름으로 검색한 시도 통계를 센다
        assertThat(disasterAlertRepository.getStatsSido(region)).extracting(RegionStat::getCount).as("시도 통계")
                .containsExactly(expected);
    }

    @Test
    @DisplayName("시도·법정동 코드·부분 문자열 검색에는 감싸는 시군구 전체 문자를 넣지 않는다")
    void otherSearchesStayTheSame() {
        // 시도·코드·이름 일부 검색 : 감싸는 시 전체 문자를 더하지 않는다
        assertThat(disasterAlertRepository.countAlerts(april().region("경기도").build())).as("시도").isEqualTo(5);
        // 호출 : 시도 검색 "전남광주통합특별시" (광산구 전체 -> 1건)
        assertThat(disasterAlertRepository.countAlerts(april().region("전남광주통합특별시").build())).as("시도").isEqualTo(1);
        // 호출 : 시도 검색 "충청북도" (영동군 전체, 증평군 전체 -> 2건)
        assertThat(disasterAlertRepository.countAlerts(april().region("충청북도").build())).as("시도").isEqualTo(2);
        // 호출 : 법정동 코드 검색, 파장동 코드를 가진 문자만 (2건)
        assertThat(disasterAlertRepository.countAlerts(april().districtCode("4111112900").build())).as("코드").isEqualTo(2);
        // 호출 : 이름 일부 검색 "당산동" (당산동, 당산동1가 -> 2건)
        assertThat(disasterAlertRepository.countAlerts(april().region("당산동").build())).as("부분 문자열").isEqualTo(2);
        // 호출 : 이름 일부 검색 "수원시 장안구" (감싸는 수원시 전체는 빼고 2건)
        assertThat(disasterAlertRepository.countAlerts(april().region("수원시 장안구").build())).as("부분 문자열").isEqualTo(2);
    }

    private AlertSearchRequest.AlertSearchRequestBuilder april() {
        return AlertSearchRequest.builder().startDate(LocalDate.of(1999, 4, 1)).endDate(LocalDate.of(1999, 4, 30));
    }

    private long mapCount(AlertSearchRequest request, RegionCodeUnit unit, String code) {
        List<RegionCodeStat> stats = disasterAlertRepository.getStatsByRegionCode(request, unit);
        return stats.stream().filter(s -> s.getCode().equals(code)).mapToLong(RegionCodeStat::getCount).sum();
    }

    private void save(String... districtCodes) {
        LocalDateTime createdAt = LocalDateTime.of(1999, 4, 10, 9, 0);
        DisasterAlert alert = DisasterAlert.builder()
                .sn(sn++).message("지역 검색 테스트").createdAt(createdAt).modifiedDate(createdAt)
                .emergencyLevel(DisasterLevel.LEVEL_1).disasterType("테스트").originalRegion("테스트")
                .build();
        for (String code : districtCodes) {
            alert.addRegionCode(code);
        }
        disasterAlertRepository.save(alert);
    }
}
