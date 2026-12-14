package com.disaster.alert.alertapi.domain.event.service;

import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.event.dashboard.ClusteringDashboardMetrics;
import com.disaster.alert.alertapi.domain.event.dto.ClusteringDashboardDailyChecksResponse;
import com.disaster.alert.alertapi.domain.event.dto.ClusteringDashboardDailyScoresResponse;
import com.disaster.alert.alertapi.domain.event.dto.ClusteringDashboardDisagreementsResponse;
import com.disaster.alert.alertapi.domain.event.evaluation.AlertSnapshot;
import com.disaster.alert.alertapi.domain.event.evaluation.AssignmentReader;
import com.disaster.alert.alertapi.domain.event.evaluation.JudgeInputAssembler;
import com.disaster.alert.alertapi.domain.event.judge.JudgeModels;
import com.disaster.alert.alertapi.domain.event.model.ClusteringDailyCheck;
import com.disaster.alert.alertapi.domain.event.model.ClusteringDailyScore;
import com.disaster.alert.alertapi.domain.event.model.ClusteringDailyScorePair;
import com.disaster.alert.alertapi.domain.event.repository.ClusteringDailyCheckRepository;
import com.disaster.alert.alertapi.domain.event.repository.ClusteringDailyScorePairRepository;
import com.disaster.alert.alertapi.domain.event.repository.ClusteringDailyScoreRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 관리자 대시보드 조회 service - 일일 구조 검사와 일일 채점 기록을 읽는다. 읽기 전용이다(LLM 도 부르지 않는다).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ClusteringDashboardService {

    // 하루 1행이라 1년도 가볍지만, 상한이 없으면 실수로 아주 넓은 범위를 요청할 수 있다(research R6)
    private static final int MAX_RANGE_DAYS = 366;

    private final ClusteringDailyCheckRepository checkRepository;
    private final ClusteringDailyScoreRepository scoreRepository;
    private final ClusteringDailyScorePairRepository pairRepository;
    private final AssignmentReader assignmentReader;

    /**
     * 날짜별 일일 채점 건수. 범위의 모든 날을 최신 먼저로 내고, 기록 없는 날은 날짜와 상태(NO_RECORD)만 채운다.
     * <p>예: 12-12 기록(과병합 2, 과소병합 1), 12-11 기록 없음 → [12-12 SCORED 과병합 2·과소병합 1, 12-11 NO_RECORD]
     *
     * @throws CustomException 범위가 잘못되면 {@code CLUSTERING_DASHBOARD_RANGE_INVALID}
     */
    public ClusteringDashboardDailyScoresResponse dailyScores(LocalDate from, LocalDate to) {
        validateRange(from, to);
        Map<LocalDate, ClusteringDailyScore> scoreByDate = scoreRepository.findByScoreDateBetween(from, to).stream()
                .collect(Collectors.toMap(ClusteringDailyScore::getScoreDate, Function.identity()));
        List<ClusteringDashboardDailyScoresResponse.Day> days = ClusteringDashboardMetrics
                .fillDays(from, to).stream()
                .map(date -> toScoreDay(date, scoreByDate.get(date)))
                .toList();
        return new ClusteringDashboardDailyScoresResponse(from, to, days);
    }

    /**
     * 그날 어긋난 쌍(과병합·과소병합)과 두 알림의 원문·수신 지역. 판사 v1·v2 로 채점한 옛 날짜도 같은 표에서 읽는다.
     * <p>예: 12-12 과병합 1쌍(알림 1·2, 이벤트 123) → pairs = [OVER_MERGED, DIFF, 123, 123, 알림 1, 알림 2]
     */
    public ClusteringDashboardDisagreementsResponse disagreements(LocalDate date) {
        Map<String, String> sigunguNames = assignmentReader.findSigunguNames();
        Map<Long, ClusteringDashboardDisagreementsResponse.Alert> alerts = new HashMap<>();
        Function<Long, ClusteringDashboardDisagreementsResponse.Alert> alertOf = id -> alerts.computeIfAbsent(id,
                key -> toAlert(assignmentReader.findAlert(key), sigunguNames));   // 한 알림이 여러 쌍에 나와도 한 번만 읽는다
        List<ClusteringDashboardDisagreementsResponse.Pair> pairs = pairRepository
                .findByScoreDateAndDisagreementIsNotNullOrderByIdAsc(date).stream()
                .map(p -> toPair(p, alertOf))
                .toList();
        return new ClusteringDashboardDisagreementsResponse(date, pairs);
    }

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

    // 일일 채점 날짜 칸 하나. 기록이 없으면 날짜와 상태만(나머지 null 은 JSON 에서 빠진다)
    private static ClusteringDashboardDailyScoresResponse.Day toScoreDay(LocalDate date, ClusteringDailyScore s) {
        if (s == null) {
            return ClusteringDashboardDailyScoresResponse.Day.noRecord(date);
        }
        ClusteringDashboardDailyScoresResponse.Judge judge = new ClusteringDashboardDailyScoresResponse.Judge(
                s.getJudgeVersion(), JudgeModels.modelOf(s.getJudgeVersion()).orElse(null));
        return new ClusteringDashboardDailyScoresResponse.Day(date, ClusteringDashboardDailyScoresResponse.Status.SCORED,
                s.getIncidentCount(), s.getPairCount(), s.getCandidatePairCount(),
                s.getCorrectlyMerged(), s.getOverMerged(), s.getMissed(),
                s.getUnsureCount(), s.getFormatFailureCount(), judge);
    }

    private static ClusteringDashboardDisagreementsResponse.Pair toPair(
            ClusteringDailyScorePair p, Function<Long, ClusteringDashboardDisagreementsResponse.Alert> alertOf) {
        return new ClusteringDashboardDisagreementsResponse.Pair(p.getDisagreement(), p.getJudgeVerdict(),
                p.getEventA(), p.getEventB(), alertOf.apply(p.getAlertA()), alertOf.apply(p.getAlertB()));
    }

    // 수신 지역은 판사 프롬프트와 같은 이름 규칙으로 보인다 - 관리자가 판사가 본 것과 같은 화면으로 판단하게
    private static ClusteringDashboardDisagreementsResponse.Alert toAlert(AlertSnapshot s, Map<String, String> sigunguNames) {
        return new ClusteringDashboardDisagreementsResponse.Alert(s.id(), s.sentAt(), s.type(),
                JudgeInputAssembler.regionNames(s, sigunguNames), s.message());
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
