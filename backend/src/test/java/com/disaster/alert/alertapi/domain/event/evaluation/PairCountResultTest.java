package com.disaster.alert.alertapi.domain.event.evaluation;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.OptionalDouble;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

class PairCountResultTest {

    // 전체를 같은 배수로 늘리면 구성비가 그대로이므로, 같은 사건 쌍만 2배로 늘려야 불변성을 확인할 수 있다.
    // Red 단계의 균형 정확도는 empty라 두 결과 모두 85.0%여야 한다는 단언에서 실패한다.
    @Test
    void 같은_사건_쌍만_두배여도_균형_정확도는_85퍼센트다() {
        // Given: (맞게 묶음, 과소병합, 과병합, 맞게 나눔)의 구성비를 1:1에서 2:1로 바꾼다.
        PairCountResult balanced = new PairCountResult(8, 2, 1, 9, 10, 10, 0, 0,
                OptionalDouble.empty(), OptionalDouble.empty(), List.of());
        PairCountResult moreSamePairs = new PairCountResult(16, 4, 1, 9, 20, 10, 0, 0,
                OptionalDouble.empty(), OptionalDouble.empty(), List.of());

        // When: 두 결과의 개수에서 대표 지표를 구한다. 반올림한 비율을 다시 평균내지 않는다.
        OptionalDouble balancedAccuracy = balanced.balancedAccuracy();
        OptionalDouble moreSameAccuracy = moreSamePairs.balancedAccuracy();

        // Then: 두 클래스 정답률은 각각 80%·90% 그대로여서 구성비와 무관하게 평균은 85%다.
        assertAll(
                () -> assertThat(balancedAccuracy).hasValue(85.0),
                () -> assertThat(moreSameAccuracy).hasValue(85.0));
    }
}
