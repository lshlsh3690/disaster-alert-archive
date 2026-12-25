package com.disaster.alert.alertapi.domain.event.comparison;

/** 프롬프트 하나를 보내고 원응답과 토큰 수를 받는다. */
public interface ModelCaller {

    record Reply(String text, long inputTokens, long outputTokens, boolean temperatureOmitted) {
    }

    Reply call(String prompt, int maxTokens) throws Exception;
}
