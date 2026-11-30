package com.disaster.alert.alertapi.global.translation;

import java.util.HashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * 요청 병합을 {@code HashMap} + {@code synchronized} 블록으로 만든 비교용 구현이다.
 * 운영 코드에서는 쓰지 않는다. 비교 결과는 {@code docs/PERF_COALESCER_CONCURRENCY.md} 를 본다.
 *
 * <p>{@link TranslationRequestCoalescer}({@code ConcurrentHashMap})와 맵·원자성 확보 수단만 다르고
 * 나머지는 일부러 똑같이 두었다(그래야 성능 차이를 잠금 방식 하나로 돌릴 수 있다).
 * 조회·등록·제거만 잠그고 work 실행과 합류 대기는 잠금 밖에서 한다.
 */
final class SynchronizedMapCoalescer<K, V> {

    private final HashMap<K, CompletableFuture<V>> inFlight = new HashMap<>();

    V coalesce(K key, Callable<V> work) throws Exception {
        CompletableFuture<V> myFuture = new CompletableFuture<>();
        CompletableFuture<V> existing;
        synchronized (inFlight) {
            existing = inFlight.putIfAbsent(key, myFuture);
        }
        if (existing != null) {
            try {
                return existing.join();
            } catch (CompletionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof Exception ex) {
                    throw ex;
                }
                if (cause instanceof Error err) {
                    throw err;
                }
                throw e;
            }
        }
        try {
            V result = work.call();
            myFuture.complete(result);
            return result;
        } catch (Throwable t) {
            myFuture.completeExceptionally(t);
            throw t;
        } finally {
            synchronized (inFlight) {
                inFlight.remove(key, myFuture);
            }
        }
    }
}
