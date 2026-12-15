package com.disaster.alert.alertapi.domain.event.model;

import com.disaster.alert.alertapi.domain.event.judge.DailyScoreCounter.DayCounts;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 클러스터링 일일 채점 결과 - 날짜당 1줄.
 *
 * <p>그날 사건 알림 쌍을 판사(LLM)가 본 판정과 시스템 묶음을 견준 건수다. 판사 판정은 정답이 아니라 참고용이라 비율·점수는 없다.
 * 판사 버전은 그날 값을 남겨 어느 모델이 판정했는지 알 수 있게 한다.
 *
 * <p>표의 {@code agreement_*} 네 컬럼(판사 일치율)은 매핑하지 않는다 - 판사 v1·v2 로 채점한 옛 행에만 값이 있고 새 행은 비어 있다(V152).
 */
@Entity
@Table(name = "clustering_daily_score")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ClusteringDailyScore {

    @Id
    @Column(name = "score_date")
    private LocalDate scoreDate;         // 채점한 날짜, 키 (예: 2026-12-12)

    @Column(name = "incident_count", nullable = false)
    private int incidentCount;           // 그 날짜 사건(INCIDENT) 알림 수 (예: 8)

    @Column(name = "pair_count", nullable = false)
    private int pairCount;               // 판사가 판정한 쌍 수, UNSURE·형식 실패 포함 (예: 300)

    @Column(name = "candidate_pair_count")
    private Integer candidatePairCount;  // 표본으로 줄이기 전의 판정 대상 쌍 수, 상한 이하인 날은 pairCount 와 같고 옛 행은 null (예: 12122)

    @Column(name = "correctly_merged", nullable = false)
    private int correctlyMerged;         // 시스템도 묶고 판사도 같은 사건으로 본 쌍 수 (예: 210)

    @Column(name = "over_merged", nullable = false)
    private int overMerged;              // 시스템은 묶었는데 판사는 다른 사건으로 본 쌍 수, 과병합 (예: 5)

    @Column(name = "missed", nullable = false)
    private int missed;                  // 시스템은 나눴는데 판사는 같은 사건으로 본 쌍 수, 과소병합 (예: 12)

    @Column(name = "unsure_count", nullable = false)
    private int unsureCount;             // 판사가 판단 불가로 답한 쌍 수 (예: 3)

    @Column(name = "format_failure_count", nullable = false)
    private int formatFailureCount;      // 판사 응답 형식이 깨져 읽지 못한 쌍 수 (예: 0)

    @Column(name = "judge_version", nullable = false, length = 16)
    private String judgeVersion;         // 그날 판정한 판사 버전 (예: "v3")

    @Column(name = "prompt_tokens", nullable = false)
    private long promptTokens;           // 판사 호출에 쓴 입력 토큰 합 (예: 152000)

    @Column(name = "completion_tokens", nullable = false)
    private long completionTokens;       // 판사 호출에서 나온 출력 토큰 합 (예: 1800)

    @Column(name = "scored_at", nullable = false)
    private LocalDateTime scoredAt;      // 채점한 시각 (예: 2026-12-13 01:00:40)

    /**
     * 그날 채점 결과 한 줄을 만든다. 같은 날을 다시 채점하지 않으므로 갱신 메서드는 두지 않는다.
     * <p>예: 2026-12-12, 사건 알림 8건, 후보 12,122쌍, 판정 300쌍 건수, 판사 v3 → 후보 수 12122·판정 쌍 수 300인 한 줄
     */
    public static ClusteringDailyScore of(LocalDate scoreDate, int incidentCount, int candidatePairCount, DayCounts counts,
                                          String judgeVersion, long promptTokens, long completionTokens,
                                          LocalDateTime scoredAt) {
        ClusteringDailyScore score = new ClusteringDailyScore();
        score.scoreDate = scoreDate;
        score.incidentCount = incidentCount;
        score.candidatePairCount = candidatePairCount;
        score.pairCount = counts.pairCount();
        score.correctlyMerged = counts.correctlyMerged();
        score.overMerged = counts.overMerged();
        score.missed = counts.missed();
        score.unsureCount = counts.unsureCount();
        score.formatFailureCount = counts.formatFailureCount();
        score.judgeVersion = judgeVersion;
        score.promptTokens = promptTokens;
        score.completionTokens = completionTokens;
        score.scoredAt = scoredAt;
        return score;
    }
}
