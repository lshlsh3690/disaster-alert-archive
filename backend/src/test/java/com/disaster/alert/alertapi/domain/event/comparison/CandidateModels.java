package com.disaster.alert.alertapi.domain.event.comparison;

import java.util.List;

/**
 * 비교에 넣는 모델 표. 가격은 100만 토큰당 달러(2026-12-25 확인, specs/judge-candidate-selection/candidate-selection.md).
 * <p>모델을 더할 때는 이 표에 한 줄을 더한다.
 */
public final class CandidateModels {

    public enum Provider { OPENAI, LOCAL }

    /** 요청 모양. LEGACY 는 지금 운영 코드가 보내는 모양(max_tokens), REASONING_OFF 는 생각을 끈 새 모델 모양. */
    public enum Style { LEGACY, REASONING_OFF, LLAMA }

    public record Model(String id, Provider provider, Style style, double inputUsd, double outputUsd) {

        /** 토큰 수에 가격을 곱한 달러. */
        public double cost(long inputTokens, long outputTokens) {
            return (inputTokens * inputUsd + outputTokens * outputUsd) / 1_000_000.0;
        }
    }

    public static final Model GPT_4O = new Model("gpt-4o", Provider.OPENAI, Style.LEGACY, 2.50, 10.00);
    public static final Model GPT_4O_MINI = new Model("gpt-4o-mini", Provider.OPENAI, Style.LEGACY, 0.15, 0.60);

    private static final List<Model> CANDIDATES = List.of(
            new Model("gpt-6-luna", Provider.OPENAI, Style.REASONING_OFF, 0.10, 0.50),
            new Model("gpt-5.6-luna", Provider.OPENAI, Style.REASONING_OFF, 0.20, 1.20),
            new Model("gpt-6.1-terra", Provider.OPENAI, Style.REASONING_OFF, 1.00, 5.00));

    private CandidateModels() {
    }

    /** 역할의 기준선(지금 운영 모델). */
    public static Model baseline(Role role) {
        return role == Role.JUDGE ? GPT_4O : GPT_4O_MINI;
    }

    /** 역할에서 기본으로 돌리는 모델: 기준선 + API 후보 3개. */
    public static List<Model> defaults(Role role) {
        List<Model> all = new java.util.ArrayList<>();
        all.add(baseline(role));
        all.addAll(CANDIDATES);
        return all;
    }

    /**
     * 이름으로 모델을 찾는다. {@code local:이름} 은 LOCAL_LLM_URL 의 llama-server 를 부른다.
     * <p>예: "local:qwen3.5-4b" → 요금 0 인 로컬 모델
     */
    public static Model of(String id) {
        if (id.startsWith("local:")) {
            return new Model(id.substring("local:".length()), Provider.LOCAL, Style.LLAMA, 0, 0);
        }
        if (id.equals(GPT_4O.id())) {
            return GPT_4O;
        }
        if (id.equals(GPT_4O_MINI.id())) {
            return GPT_4O_MINI;
        }
        return CANDIDATES.stream().filter(m -> m.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("모델 표에 없는 모델: " + id));
    }
}
