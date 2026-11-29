package com.disaster.alert.alertapi.global.translation.experiment;

import java.util.concurrent.Callable;

/** 비교 대상 세 구현을 같은 모양으로 부르기 위한 실험 전용 인터페이스. */
@FunctionalInterface
public interface Coalescer<K, V> {

    V coalesce(K key, Callable<V> work) throws Exception;
}
