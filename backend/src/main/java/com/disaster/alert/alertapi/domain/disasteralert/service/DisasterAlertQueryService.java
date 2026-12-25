package com.disaster.alert.alertapi.domain.disasteralert.service;

import com.disaster.alert.alertapi.domain.disasteralert.dto.AlertSummary;
import com.disaster.alert.alertapi.domain.disasteralert.repository.DisasterAlertRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * 알림 조회 전용 서비스 — 다른 맥락(기록관 등)이 알림을 읽을 때 거치는 입구.
 *
 * <p>874줄짜리 {@code DisasterAlertService}(수집·번역·통계 혼재)에 조회를 더하지 않으려고 분리했다(헌법 VII).
 */
@Service
@RequiredArgsConstructor
public class DisasterAlertQueryService {

    private final DisasterAlertRepository disasterAlertRepository;

    /** sn 알림의 요약(+ 속한 사건의 대표 sn). 수집된 적 없는 sn 이면 빈 값(404 로 바꾸는 것은 호출한 쪽 몫). */
    @Transactional(readOnly = true)
    public Optional<AlertSummary> findAlertSummary(Long sn) {
        return disasterAlertRepository.findAlertSummaryBySn(sn);
    }
}
