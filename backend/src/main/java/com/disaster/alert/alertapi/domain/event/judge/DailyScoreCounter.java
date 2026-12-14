package com.disaster.alert.alertapi.domain.event.judge;

import com.disaster.alert.alertapi.domain.event.evaluation.LabelJson.Label;
import com.disaster.alert.alertapi.domain.event.evaluation.PairCountResult;
import com.disaster.alert.alertapi.domain.event.evaluation.PairCounter;
import com.disaster.alert.alertapi.domain.event.evaluation.PairCounter.Observation;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Optional;

/**
 * 일일 채점에서 판사 판정과 시스템 배정을 견줘 쌍마다 어긋난 방향과 그날 건수를 정한다.
 * 판사 판정은 정답이 아니라 참고용이라 비율·점수는 만들지 않고 건수만 낸다.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class DailyScoreCounter {

    /** 시스템 배정과 판사 판정이 어긋난 방향. */
    public enum Disagreement {
        /** 시스템은 같은 이벤트에 넣었는데 판사는 다른 사건이라고 봄 */
        OVER_MERGED,
        /** 시스템은 다른 이벤트에 넣었는데 판사는 같은 사건이라고 봄 */
        MISSED
    }

    /**
     * 판정한 쌍 하나. alertA 는 두 알림 중 작은 id 다.
     * <p>예: (101, 205, 시스템 같은 이벤트, DIFF) → 과병합 쌍
     */
    public record JudgedPair(long alertA, long alertB, boolean systemSameEvent, JudgeVerdict verdict) {
    }

    /**
     * 그날 건수. pairCount 는 UNSURE·형식 실패를 포함한 판정 쌍 수다.
     * <p>예: 11쌍 중 맞게 묶음 6, 과병합 2, 과소병합 1, 모름 1, 형식 실패 1 → DayCounts(11, 6, 2, 1, 1, 1)
     */
    public record DayCounts(int pairCount, int correctlyMerged, int overMerged, int missed,
                            int unsureCount, int formatFailureCount) {
    }

    /**
     * 쌍 하나가 어느 쪽으로 어긋났는지 정한다. 맞춘 쌍과 UNSURE·형식 실패는 어긋남이 없다.
     * <p>예: 시스템 같은 이벤트 + 판사 DIFF → 과병합, 시스템 다른 이벤트 + 판사 SAME → 과소병합, 시스템 같은 이벤트 + 판사 SAME → 없음
     */
    public static Optional<Disagreement> disagreementOf(boolean systemSameEvent, JudgeVerdict verdict) {
        if (systemSameEvent && verdict == JudgeVerdict.DIFF) {
            return Optional.of(Disagreement.OVER_MERGED);
        }
        if (!systemSameEvent && verdict == JudgeVerdict.SAME) {
            return Optional.of(Disagreement.MISSED);
        }
        return Optional.empty();
    }

    /**
     * 판정한 쌍들로 그날 건수를 센다.
     * <p>예: 같은 이벤트 SAME·DIFF, 다른 이벤트 SAME·DIFF, UNSURE 1 → 판정 5, 맞게 묶음 1, 과병합 1, 과소병합 1, UNSURE 1
     */
    public static DayCounts count(List<JudgedPair> pairs) {
        // 1) SAME·DIFF 로 답한 쌍만 판정을 라벨로 보고 PairCounter 로 센다. 대상 쌍은 두 알림 모두 이벤트에 배정된 것뿐이라 assigned 는 true
        List<Observation> observations = pairs.stream()
                .filter(p -> p.verdict() == JudgeVerdict.SAME || p.verdict() == JudgeVerdict.DIFF)
                .map(p -> new Observation(p.alertA(), p.alertB(),
                        p.verdict() == JudgeVerdict.SAME ? Label.SAME : Label.DIFF, true, p.systemSameEvent()))
                .toList();
        PairCountResult counted = PairCounter.count(observations);
        // 2) UNSURE·형식 실패는 판정이 아니라 PairCounter 에 넣지 않고 원인별로 따로 센다
        return new DayCounts(pairs.size(), counted.correctlyMerged(), counted.overMerged(), counted.missed(),
                countOf(pairs, JudgeVerdict.UNSURE), countOf(pairs, JudgeVerdict.FORMAT_FAILURE));
    }

    private static int countOf(List<JudgedPair> pairs, JudgeVerdict verdict) {
        return (int) pairs.stream().filter(p -> p.verdict() == verdict).count();
    }
}
