package com.disaster.alert.alertapi.domain.event.judge;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 하루 판정 쌍 상한을 넘는 날의 표본 추출. 판정은 유료라 큰 사건 날 비용을 상한으로 묶고, 같은 날은 언제 다시 채점해도
 * 같은 쌍을 판정해야 한다. DB·Spring 없는 단위 테스트다.
 */
class PairSamplerTest {

    private static final List<Long> THOUSAND = LongStream.rangeClosed(1, 1000).boxed().toList();

    // 결정: 후보가 상한 이하인 날은 전부 판정한다(표본으로 줄일 이유가 없다)
    @Test
    void 후보가_상한_이하면_입력을_그대로_돌려준다() {
        List<Long> candidates = List.of(3L, 7L, 9L);

        assertThat(PairSampler.sample(candidates, 3, 1L)).containsExactly(3L, 7L, 9L);
    }

    // 결정: 상한을 넘으면 정확히 상한 개수만 판정하고, 고른 쌍은 후보 안에서 겹치지 않는다(같은 쌍을 두 번 판정하면 돈만 든다)
    @Test
    void 후보가_상한을_넘으면_후보_중_상한_개수를_중복_없이_고른다() {
        List<Long> sampled = PairSampler.sample(THOUSAND, 300, 20434L);

        assertThat(sampled).hasSize(300);
        assertThat(sampled).doesNotHaveDuplicates();
        assertThat(THOUSAND).containsAll(sampled);
    }

    // 결정: 같은 날(같은 시드)은 언제 다시 돌려도 같은 표본이다. 다른 날(다른 시드)은 다른 표본이라 매일 같은 자리만 보지 않는다
    @Test
    void 같은_시드는_같은_표본이고_다른_시드는_다른_표본이다() {
        List<Long> first = PairSampler.sample(THOUSAND, 300, 20434L);

        assertThat(PairSampler.sample(THOUSAND, 300, 20434L)).isEqualTo(first);
        assertThat(PairSampler.sample(THOUSAND, 300, 20435L)).isNotEqualTo(first);
    }

    // 결정: 표본은 후보 순서(쌍 id 오름차순)를 지켜 판정 순서도 날마다 고정된다
    @Test
    void 표본은_후보_순서를_지킨다() {
        assertThat(PairSampler.sample(THOUSAND, 300, 20434L)).isSorted();
    }

    @Test
    void 원본_후보_목록을_바꾸지_않는다() {
        List<Long> candidates = new ArrayList<>(THOUSAND);

        PairSampler.sample(candidates, 300, 20434L);

        assertThat(candidates).isEqualTo(THOUSAND);
    }
}
