package com.disaster.alert.alertapi.global.translation.experiment;

import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlertTranslationId;

/** 호출자들이 같은 키를 쓰는지, 호출자마다 다른 키를 쓰는지. */
public enum KeyMode {
    SAME,
    DISTINCT;

    /** 운영과 같은 키 타입. 호출자마다 새 객체를 만들어 equals 비교가 실제로 일어나게 한다. */
    DisasterAlertTranslationId keyFor(int caller) {
        long alertId = this == SAME ? 1L : 1L + caller;
        return new DisasterAlertTranslationId(alertId, "JA");
    }
}
