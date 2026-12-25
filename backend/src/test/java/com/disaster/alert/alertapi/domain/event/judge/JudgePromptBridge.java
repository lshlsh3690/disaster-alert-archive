package com.disaster.alert.alertapi.domain.event.judge;

import com.disaster.alert.alertapi.domain.event.judge.ClusteringJudge.JudgeInput;

/** 비교 도구가 운영 판사의 프롬프트 생성·응답 해석을 그대로 쓰게 하는 통로(둘 다 패키지 전용이라 같은 패키지에 둔다). */
public final class JudgePromptBridge {

    private JudgePromptBridge() {
    }

    /** 운영 판사가 보내는 프롬프트 그대로. */
    public static String prompt(JudgeInput input) {
        return ClusteringJudge.buildPrompt(input);
    }

    /** 운영 판사의 응답 해석 그대로. */
    public static JudgeVerdict parse(String response) {
        return ClusteringJudge.parseResponse(response);
    }
}
