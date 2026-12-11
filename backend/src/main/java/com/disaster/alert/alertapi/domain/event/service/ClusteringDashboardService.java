package com.disaster.alert.alertapi.domain.event.service;

import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.event.dashboard.ClusteringDashboardMetrics;
import com.disaster.alert.alertapi.domain.event.dto.ClusteringDashboardDailyChecksResponse;
import com.disaster.alert.alertapi.domain.event.model.ClusteringDailyCheck;
import com.disaster.alert.alertapi.domain.event.repository.ClusteringDailyCheckRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 관리자 대시보드 조회 service - 일일 구조 검사 기록을 읽는다. 읽기 전용이다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ClusteringDashboardService {

    // 하루 1행이라 1년도 가볍지만, 상한이 없으면 실수로 아주 넓은 범위를 요청할 수 있다(research R6)
    private static final int MAX_RANGE_DAYS = 366;

    private final ClusteringDailyCheckRepository checkRepository;

    /**
     * 날짜별 구조 검사. 범위의 모든 날을 최신 먼저로 내고, 검사 기록이 없는 날은 recorded=false 만 채운다
     * (0건으로 지어내면 검사가 안 돈 날과 문제없는 날이 구별되지 않는다).
     *
     * @throws CustomException 범위가 잘못되면 {@code CLUSTERING_DASHBOARD_RANGE_INVALID}
     */
    public ClusteringDashboardDailyChecksResponse dailyChecks(LocalDate from, LocalDate to) {
        validateRange(from, to);
        Map<LocalDate, ClusteringDailyCheck> checkByDate = checkRepository.findByCheckDateBetween(from, to).stream()
                .collect(Collectors.toMap(ClusteringDailyCheck::getCheckDate, Function.identity()));
        List<ClusteringDashboardDailyChecksResponse.Day> days = ClusteringDashboardMetrics
                .fillDays(from, to).stream()
                .map(date -> toCheckDay(date, checkByDate.get(date)))
                .toList();
        return new ClusteringDashboardDailyChecksResponse(from, to, days);
    }

    // 구조 검사 날짜 칸 하나. 기록 없으면 recorded=false 만
    private static ClusteringDashboardDailyChecksResponse.Day toCheckDay(LocalDate date, ClusteringDailyCheck check) {
        if (check == null) {
            return new ClusteringDashboardDailyChecksResponse.Day(date, false, null, null, null, null);
        }
        // attention = 미배정 또는 임베딩 없음이 하나라도 있는 날(관리자가 문제 있는 날을 바로 찾게)
        boolean attention = check.getUnassignedCount() > 0 || check.getNoEmbeddingCount() > 0;
        return new ClusteringDashboardDailyChecksResponse.Day(date, true, check.getIncidentCount(),
                check.getUnassignedCount(), check.getNoEmbeddingCount(), attention);
    }

    // 조회 범위: 시작 <= 끝, 길이(양 끝 포함) <= 366일. 어기면 400
    private static void validateRange(LocalDate from, LocalDate to) {
        if (from.isAfter(to)) {
            throw new CustomException(ErrorCode.CLUSTERING_DASHBOARD_RANGE_INVALID, "시작 날짜가 끝 날짜보다 늦습니다.");
        }
        if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_RANGE_DAYS) {
            throw new CustomException(ErrorCode.CLUSTERING_DASHBOARD_RANGE_INVALID,
                    "조회 범위는 최대 " + MAX_RANGE_DAYS + "일입니다.");
        }
    }
}
