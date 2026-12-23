package com.disaster.alert.alertapi.domain.disasteralert.repository;

import com.disaster.alert.alertapi.domain.disasteralert.model.DashboardWindow;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.global.testsupport.IntegrationTest;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 대시보드 요약의 오늘·최근 7일 건수가 KST 자정 경계를 지키는지 실제 DB 로 검증한다.
 * 기존 데이터와 섞이지 않게 먼 미래 날짜를 쓰고, 넣기 전후 차이만 본다. 데이터는 테스트 트랜잭션과 함께 롤백된다.
 */
@IntegrationTest
@Transactional
class DashboardCountRepositoryTest {

    @Autowired
    private DisasterAlertRepository disasterAlertRepository;

    @Test
    @DisplayName("최근 7일은 6일 전 0시부터 세고, 그 1초 전 알림은 빼며, 오늘은 그날 0시부터 센다")
    void 최근_7일과_오늘의_경계() {
        DashboardWindow window = DashboardWindow.of(LocalDate.of(2999, 1, 8));
        long weekBefore = disasterAlertRepository.countCreatedSince(window.weekStart());
        long todayBefore = disasterAlertRepository.countCreatedSince(window.todayStart());

        save(990_000_001L, LocalDateTime.of(2999, 1, 1, 23, 59, 59)); // 최근 7일 밖
        save(990_000_002L, LocalDateTime.of(2999, 1, 2, 0, 0));       // 최근 7일 첫 순간
        save(990_000_003L, LocalDateTime.of(2999, 1, 7, 23, 59, 59)); // 어제
        save(990_000_004L, LocalDateTime.of(2999, 1, 8, 0, 0));       // 오늘 첫 순간

        assertThat(disasterAlertRepository.countCreatedSince(window.weekStart()) - weekBefore).isEqualTo(3);
        assertThat(disasterAlertRepository.countCreatedSince(window.todayStart()) - todayBefore).isEqualTo(1);
    }

    private void save(long sn, LocalDateTime createdAt) {
        disasterAlertRepository.saveAndFlush(DisasterAlert.builder()
                .sn(sn)
                .message("대시보드 건수 테스트 " + sn)
                .disasterType("기타")
                .createdAt(createdAt)
                .build());
    }
}
