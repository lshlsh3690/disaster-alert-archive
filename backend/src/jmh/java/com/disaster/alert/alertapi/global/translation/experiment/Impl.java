package com.disaster.alert.alertapi.global.translation.experiment;

import com.disaster.alert.alertapi.global.translation.TranslationRequestCoalescer;

/** 실험 대상. 세 구현 모두 바운드 메서드 참조로 감싸 호출 단계 수를 똑같이 맞춘다. */
public enum Impl {
    /** 개선안. */
    A,
    /** HashMap + synchronized. */
    B,
    /** 현재 운영 코드. */
    C;

    public <K, V> Coalescer<K, V> create() {
        return switch (this) {
            case A -> new IdealCoalescer<K, V>()::coalesce;
            case B -> new SynchronizedMapCoalescer<K, V>()::coalesce;
            case C -> new TranslationRequestCoalescer<K, V>()::coalesce;
        };
    }
}
