package com.disaster.alert.alertapi.domain.event.judge;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.Map;
import java.util.Optional;

/**
 * 판사 프롬프트 버전마다 쓴 모델. 일일 채점 기록에는 버전만 남아, 화면이 그날 어떤 모델이 판정했는지 여기서 찾는다.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class JudgeModels {

    private static final Map<String, String> MODEL_BY_VERSION = Map.of(
            "v1", "gpt-4o",
            "v2", "gpt-4o-mini",
            "v3", "gpt-4o",
            "v4", "gpt-5.6-luna");

    /**
     * 판사 버전의 모델 이름을 찾는다. 모르는 버전이면 비어 있다.
     * <p>예: "v2" → gpt-4o-mini, "v4" → gpt-5.6-luna, "v9" → 없음
     */
    public static Optional<String> modelOf(String version) {
        return Optional.ofNullable(MODEL_BY_VERSION.get(version));
    }
}
