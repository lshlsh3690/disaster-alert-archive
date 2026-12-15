package com.disaster.alert.alertapi.domain.disasteralert.service;

import com.disaster.alert.alertapi.domain.disasteralert.repository.DisasterAlertRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 저장된 재난문자를 분류해 alert_kind 에 기록한다. 수집 스케줄러가 새 알림마다 부르며,
 * 실패는 null(미분류)로 남기고 예외를 밖으로 내보내지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AlertKindService {

    private final DisasterAlertRepository disasterAlertRepository;
    private final AlertKindClassifier alertKindClassifier;

    // 입력 데이터 -> 데이터 변화 -> 출력
    // 알림 id 501 -> alert_kind NULL -> ADVISORY ("[경주시] 폭염주의보 발효") -> 출력 없음
    // 알림 id 502 -> alert_kind NULL -> INCIDENT ("[구로구] 건물 화재 발생") -> 출력 없음
    // 알림 id 503 -> alert_kind NULL -> NULL 유지 (분류 불가·DB 오류, 로그에 alertId=503) -> 출력 없음
    public void classifyAndSave(Long alertId) {
        try {
            // 1) 읽기 → 2) 분류 → 3) 값이 있을 때만 저장(empty 는 미분류 null 유지)
            disasterAlertRepository.findById(alertId).ifPresent(alert ->
                    alertKindClassifier.classify(alert.getDisasterType(), alert.getMessage()).ifPresent(kind ->
                            disasterAlertRepository.updateAlertKind(alertId, kind)));
        } catch (Exception e) {
            // 4) DB 장애 등도 삼킨다 — 분류가 수집 루프를 끊으면 안 된다. 미분류 알림은 이 로그의 alertId 로 찾는다.
            log.warn("알림 분류 저장 실패, 미분류로 둡니다: alertId={}, {}", alertId, e.toString());
        }
    }
}
