package com.disaster.alert.alertapi.domain.event.evaluation;

import java.util.List;
import java.util.OptionalDouble;

/**
 * PairCounter 가 세어 낸 결과. ReportFormatter 가 이 값을 읽어 리포트를 만든다.
 * 비율은 퍼센트 값(0~100)이고, 분모가 0 이면 empty 다.
 *
 * <p>sameEventPairs 는 같은 사건 쌍 수(맞게 묶음 + 과소병합), differentEventPairs 는 다른 사건 쌍 수(과병합 + 맞게 나눔)로,
 * 빠짐없이 묶은 비율·따로 둔 비율의 분모다. 만드는 쪽이 위 합으로 넣는다.
 */
public record PairCountResult(int correctlyMerged, int missed, int overMerged, int correctlySeparated,
                              int sameEventPairs, int differentEventPairs,
                              int excludedUnsure, int excludedUnassigned,
                              OptionalDouble underMergeRate, OptionalDouble overMergeRate,
                              List<WrongPair> wrongPairs) {

    /** 다른 사건 쌍 중 따로 둔 비율(%). 다른 사건 쌍 자체가 없으면 empty다. */
    public OptionalDouble separation() {
        return ratio(correctlySeparated, differentEventPairs);
    }

    /**
     * 구성비와 무관하게 두 클래스의 정답률을 같은 비중으로 읽는 대표 지표(%).
     * 한쪽 클래스라도 없으면 전체 품질을 비교할 수 없으므로 empty다.
     *
     * <p>공식: 균형정확도 = (재현율 + 특이도) / 2 = (TP/(TP+FN) + TN/(TN+FP)) / 2
     * <ul>
     *   <li>TP = correctlyMerged (같은 사건을 맞게 묶음)</li>
     *   <li>FN = missed (같은 사건인데 따로 둠 = 과소병합)</li>
     *   <li>FP = overMerged (다른 사건인데 묶음 = 과병합)</li>
     *   <li>TN = correctlySeparated (다른 사건을 맞게 나눔)</li>
     *   <li>TP+FN = sameEventPairs (같은 사건 쌍 수), TN+FP = differentEventPairs (다른 사건 쌍 수)</li>
     * </ul>
     * 예: (129/146 + 70/81) / 2 ≈ 87.4%
     */
    public OptionalDouble balancedAccuracy() {
        // 1) 한쪽 분모가 없을 때 다른 쪽 정답률만 대표 점수로 쓰지 않는다.
        int same = sameEventPairs;
        int different = differentEventPairs;
        if (same <= 0 || different <= 0) {
            return OptionalDouble.empty();
        }
        // 2) 표시용으로 반올림된 비율을 평균내지 않고 원래 개수에서 바로 계산한다.
        return OptionalDouble.of((correctlyMerged * 100.0 / same + correctlySeparated * 100.0 / different) / 2);
    }

    /**
     * 맞게 묶은 비율(%) = 묶은 쌍 중 맞게 묶은 비율 = 맞게 묶음 ÷ (맞게 묶음 + 과병합). 과병합율의 반대편 수치다.
     * 묶은 쌍이 하나도 없으면 비율을 정할 수 없어 empty 다(0% 로 쓰면 "전부 틀림" 으로 읽힌다).
     */
    public OptionalDouble purity() {
        return ratio(correctlyMerged, mergedPairs());
    }

    /**
     * 빠짐없이 묶은 비율(%) = 같은 사건 쌍 중 실제로 묶은 비율 = 맞게 묶음 ÷ (맞게 묶음 + 과소병합). 과소병합율의 반대편 수치다.
     * 같은 사건 쌍이 하나도 없으면 empty.
     */
    public OptionalDouble completeness() {
        return ratio(correctlyMerged, sameEventPairs);
    }

    /** 맞게 묶은 비율의 분모 = 시스템이 묶은 쌍 수(맞게 묶음 + 과병합). 리포트가 분자/분모를 그대로 보일 때 쓴다. */
    public int mergedPairs() {
        return correctlyMerged + overMerged;
    }

    // 분모 0 은 empty: 비율을 0 이나 100 으로 지어내지 않는다
    private static OptionalDouble ratio(int numerator, int denominator) {
        return denominator == 0 ? OptionalDouble.empty() : OptionalDouble.of(numerator * 100.0 / denominator);
    }

    // 과소병합(MISSED), 과병합(OVER_MERGED)
    public enum ErrorType { MISSED, OVER_MERGED }

    public record WrongPair(long alertA, long alertB, ErrorType kind) {
    }
}
