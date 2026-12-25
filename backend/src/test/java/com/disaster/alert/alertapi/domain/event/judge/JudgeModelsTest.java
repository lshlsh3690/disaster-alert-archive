package com.disaster.alert.alertapi.domain.event.judge;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 판사 버전 → 모델 이름. 일일 채점 기록에는 버전만 있어 관리자 화면의 모델 칸이 이 표에서 나온다. DB·Spring 없는 단위 테스트다.
 */
class JudgeModelsTest {

    // 사실: v1(2026-11-17 채점)은 gpt-4o, v2(11-18 ~ 12-10)는 gpt-4o-mini 였고 v3 는 다시 gpt-4o 다(옛 JudgeVersionCatalog,
    // V146 시드 주석). v4 는 gpt-4o 종료에 대비해 바꾼 gpt-5.6-luna 다. 옛 기록이 다른 모델 이름으로 보이면 그날 판정을 잘못 읽는다
    @Test
    void 판사_버전마다_그때_쓴_모델이_나온다() {
        assertThat(JudgeModels.modelOf("v1")).contains("gpt-4o");
        assertThat(JudgeModels.modelOf("v2")).contains("gpt-4o-mini");
        assertThat(JudgeModels.modelOf("v3")).contains("gpt-4o");
        assertThat(JudgeModels.modelOf("v4")).contains("gpt-5.6-luna");
    }

    // 결정: 모르는 버전은 모델을 지어내지 않고 비운다(화면은 model 을 null 로 받는다)
    @Test
    void 모르는_버전은_모델이_없다() {
        assertThat(JudgeModels.modelOf("v9")).isEmpty();
    }
}
