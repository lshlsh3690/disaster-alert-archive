package com.disaster.alert.alertapi.domain.event.comparison;

import java.util.List;
import java.util.Map;

/**
 * candidate-selection.md 6절의 세는 방법과 탈락 규칙. 순수 계산이다.
 * UNSURE·형식 실패는 틀린 것으로 세고, 분모는 사람 라벨의 SAME·DIFF 쌍 수로 고정한다.
 */
public final class Scorer {

    static final int FORMAT_FAILURE_LIMIT = 3; // 이 수 이상이면 탈락
    static final int SAME_LOSS_LIMIT = 5;      // 같은 사건 순손실이 이 수 이상이면 탈락
    static final int DIFF_LOSS_LIMIT = 3;      // 다른 사건 순손실이 이 수 이상이면 탈락

    /** 한 번 돌린 결과. netLoss = 기준선만 맞힌 쌍 - 후보만 맞힌 쌍. */
    public record RunScore(int sameCorrect, int sameTotal, int diffCorrect, int diffTotal,
                           int unsure, int formatFailures, int netLossSame, int netLossDiff) {

        public boolean eliminated() {
            return formatFailures >= FORMAT_FAILURE_LIMIT
                    || netLossSame >= SAME_LOSS_LIMIT || netLossDiff >= DIFF_LOSS_LIMIT;
        }

        public double balancedAccuracy() {
            return (ratio(sameCorrect, sameTotal) + ratio(diffCorrect, diffTotal)) / 2;
        }

        private static double ratio(int num, int den) {
            return den == 0 ? 0 : (double) num / den;
        }
    }

    private Scorer() {
    }

    /**
     * 기준선이 한 쌍을 맞혔는지: 여러 번 돌린 것의 과반.
     * <p>예: 3번 중 2번 맞힘 → true
     */
    public static boolean majorityCorrect(Answer label, List<Answer> runs) {
        return runs.stream().filter(a -> a == label).count() * 2 > runs.size();
    }

    /**
     * 한 번 돌린 답을 센다. 모든 문제에 답이 있어야 한다(호출이 빠진 실행은 세지 않는다).
     *
     * @param answers         문제 id → 이번 실행의 답
     * @param baselineCorrect 문제 id → 기준선이 맞혔는지
     */
    public static RunScore score(List<Case> cases, Map<String, Answer> answers, Map<String, Boolean> baselineCorrect) {
        int sameCorrect = 0, sameTotal = 0, diffCorrect = 0, diffTotal = 0, unsure = 0, failures = 0;
        int lossSame = 0, lossDiff = 0;
        for (Case c : cases) {
            Answer answer = answers.get(c.id());
            if (answer == null) {
                throw new IllegalStateException("답이 없는 쌍이 있어 셀 수 없습니다: " + c.id());
            }
            boolean correct = answer == c.label();
            boolean base = baselineCorrect.get(c.id());
            int loss = (base && !correct ? 1 : 0) - (!base && correct ? 1 : 0);
            if (c.label() == Answer.SAME) {
                sameTotal++;
                sameCorrect += correct ? 1 : 0;
                lossSame += loss;
            } else {
                diffTotal++;
                diffCorrect += correct ? 1 : 0;
                lossDiff += loss;
            }
            unsure += answer == Answer.UNSURE ? 1 : 0;
            failures += answer == Answer.FORMAT_FAILURE ? 1 : 0;
        }
        return new RunScore(sameCorrect, sameTotal, diffCorrect, diffTotal, unsure, failures, lossSame, lossDiff);
    }
}
