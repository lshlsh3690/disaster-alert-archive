package com.disaster.alert.alertapi.domain.event.judge;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

/**
 * 하루 판정 쌍이 상한을 넘을 때 판사에게 물을 쌍을 무작위로 고른다. 같은 시드면 항상 같은 쌍을 고른다.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class PairSampler {

    /**
     * 후보가 상한 이하면 그대로, 넘으면 시드로 정한 무작위 표본 limit 개를 입력 순서대로 돌려준다. 입력은 바꾸지 않는다.
     * <p>예: 후보 1~1000, 상한 300, 시드 20434 → 후보 중 300개(오름차순 유지), 같은 시드로 다시 부르면 같은 300개
     */
    public static <T> List<T> sample(List<T> candidates, int limit, long seed) {
        if (candidates.size() <= limit) {
            return candidates;
        }
        List<Integer> positions = new ArrayList<>(IntStream.range(0, candidates.size()).boxed().toList());
        Collections.shuffle(positions, new Random(seed));                                   // Random(seed)·shuffle 은 알고리즘이 명세돼 있어 같은 시드면 같은 순서다
        return positions.subList(0, limit).stream().sorted().map(candidates::get).toList(); // 위치 오름차순으로 되돌려 후보 순서를 지킨다
    }
}
