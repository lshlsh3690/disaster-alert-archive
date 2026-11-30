package com.disaster.alert.alertapi.global.translation.experiment;

import com.disaster.alert.alertapi.global.translation.TranslationRequestCoalescer;

/** 실험 대상. 세 구현 모두 바운드 메서드 참조로 감싸 호출 단계 수를 똑같이 맞춘다. */
public enum Impl {
    /** 개선안. */
    IMPROVED,
    /** HashMap + synchronized. */
    SYNCHRONIZED,
    /** 현재 운영 코드. */
    CONCURRENT_HASH_MAP;

    public <K, V> Coalescer<K, V> create() {
        return switch (this) {
            case IMPROVED -> new IdealCoalescer<K, V>()::coalesce;
            case SYNCHRONIZED -> new SynchronizedMapCoalescer<K, V>()::coalesce;
            case CONCURRENT_HASH_MAP -> new TranslationRequestCoalescer<K, V>()::coalesce;
        };
    }
}
