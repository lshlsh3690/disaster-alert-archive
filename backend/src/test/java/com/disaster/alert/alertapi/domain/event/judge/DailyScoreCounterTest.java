package com.disaster.alert.alertapi.domain.event.judge;

import com.disaster.alert.alertapi.domain.event.judge.DailyScoreCounter.DayCounts;
import com.disaster.alert.alertapi.domain.event.judge.DailyScoreCounter.Disagreement;
import com.disaster.alert.alertapi.domain.event.judge.DailyScoreCounter.JudgedPair;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 일일 채점의 건수 규칙 — 판사 판정과 시스템 배정을 견줘 쌍마다 어긋난 방향과 그날 건수를 정한다. DB·Spring 없는 단위 테스트다.
 */
class DailyScoreCounterTest {

    // 결정: 시스템이 묶었는데 판사가 다른 사건이라 하면 과병합, 시스템이 나눴는데 판사가 같은 사건이라 하면 과소병합이다.
    // 맞춘 쌍(묶음+SAME, 나눔+DIFF)과 판사가 답하지 못한 쌍(UNSURE·형식 실패)은 어긋남이 아니다 — 관리자 화면에 올리지 않는다
    @Test
    void 시스템_묶음과_판사_DIFF_는_과병합이고_시스템_분리와_판사_SAME_은_과소병합이다() {
        assertThat(DailyScoreCounter.disagreementOf(true, JudgeVerdict.DIFF)).contains(Disagreement.OVER_MERGED);
        assertThat(DailyScoreCounter.disagreementOf(false, JudgeVerdict.SAME)).contains(Disagreement.MISSED);

        assertThat(DailyScoreCounter.disagreementOf(true, JudgeVerdict.SAME)).isEmpty();
        assertThat(DailyScoreCounter.disagreementOf(false, JudgeVerdict.DIFF)).isEmpty();
        assertThat(DailyScoreCounter.disagreementOf(true, JudgeVerdict.UNSURE)).isEmpty();
        assertThat(DailyScoreCounter.disagreementOf(false, JudgeVerdict.FORMAT_FAILURE)).isEmpty();
    }

    // 결정: 그날 건수는 판정 쌍 수(UNSURE·형식 실패 포함)와 맞게 묶음·과병합·과소병합, 그리고 UNSURE·형식 실패를 따로 센다.
    // UNSURE·형식 실패는 원인이 달라(판사가 모른다 / 응답 형식 오류) 섞지 않고, 과병합·과소병합 건수에도 넣지 않는다.
    // 시스템이 나눴고 판사도 다른 사건이라 한 쌍(제대로 나눔)은 어느 건수에도 들어가지 않는다
    @Test
    void 판정_쌍으로_맞게_묶음_과병합_과소병합과_UNSURE_형식_실패를_따로_센다() {
        List<JudgedPair> pairs = List.of(
                new JudgedPair(1, 2, true, JudgeVerdict.SAME),             // 맞게 묶음
                new JudgedPair(1, 3, true, JudgeVerdict.DIFF),             // 과병합
                new JudgedPair(1, 4, true, JudgeVerdict.DIFF),             // 과병합
                new JudgedPair(1, 5, false, JudgeVerdict.SAME),            // 과소병합
                new JudgedPair(1, 6, false, JudgeVerdict.DIFF),            // 제대로 나눔
                new JudgedPair(1, 7, true, JudgeVerdict.UNSURE),           // UNSURE
                new JudgedPair(1, 8, false, JudgeVerdict.FORMAT_FAILURE)); // 형식 실패

        DayCounts counts = DailyScoreCounter.count(pairs);

        assertThat(counts).isEqualTo(new DayCounts(7, 1, 2, 1, 1, 1));
    }

    // 결정: 판정 쌍이 없는 날도 0건으로 센다 — 스케줄러는 이 행이 있어야 그날을 다시 채점(유료)하지 않는다
    @Test
    void 판정_쌍이_없으면_모두_0이다() {
        assertThat(DailyScoreCounter.count(List.of())).isEqualTo(new DayCounts(0, 0, 0, 0, 0, 0));
    }
}
