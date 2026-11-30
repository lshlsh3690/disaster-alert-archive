package com.disaster.alert.alertapi.global.translation.experiment;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 개선안(IMPROVED). ConcurrentHashMap 구현과 다른 점은 네 가지다.
 *
 * <ol>
 *   <li>합류자는 잠금 없는 {@code get} 으로 먼저 확인한다. future 를 만들지 않고, 키가 bin 의
 *       첫 노드가 아니어도 bin 잠금을 잡지 않는다. 대신 실행자 경로는 조회가 한 번 늘어난다.</li>
 *   <li>실패는 항상 {@link CompletionException} 으로 한 겹 감싸 완료한다. work 가
 *       CompletionException 자체를 던져도 합류자가 원인이 아니라 그 예외를 받는다.</li>
 *   <li>실패하면 맵에서 <b>먼저 제거하고</b> 완료한다. 실패를 본 합류자가 곧바로 다시 불러도
 *       지난 실패를 받지 않는다. 성공은 지금처럼 완료한 뒤 제거한다(늦게 온 호출이 결과를 재사용).</li>
 *   <li>실행자 스레드가 work 안에서 같은 키를 다시 부르면 영구 대기 대신 예외를 던진다.</li>
 * </ol>
 */
final class IdealCoalescer<K, V> {

    /** 만든 스레드를 기억하는 future. 재진입(자기 자신 대기) 판별에만 쓴다. */
    private static final class Flight<V> extends CompletableFuture<V> {
        private final Thread owner = Thread.currentThread();
    }

    private final ConcurrentHashMap<K, Flight<V>> inFlight = new ConcurrentHashMap<>();

    V coalesce(K key, Callable<V> work) throws Exception {
        Flight<V> flight = inFlight.get(key);
        if (flight == null) {
            Flight<V> mine = new Flight<>();
            flight = inFlight.putIfAbsent(key, mine);
            if (flight == null) {
                return execute(key, work, mine);
            }
        }
        return await(flight);
    }

    private V execute(K key, Callable<V> work, Flight<V> mine) throws Exception {
        V result;
        try {
            result = work.call();
        } catch (Throwable failure) {
            try {
                inFlight.remove(key, mine);
            } finally {
                mine.completeExceptionally(new CompletionException(failure));
            }
            throw failure;
        }
        try {
            mine.complete(result);
        } finally {
            inFlight.remove(key, mine);
        }
        return result;
    }

    private V await(Flight<V> flight) {
        if (flight.owner == Thread.currentThread() && !flight.isDone()) {
            throw new IllegalStateException("work 안에서 같은 키를 다시 호출했다");
        }
        try {
            return flight.join();
        } catch (CompletionException wrapper) {
            throw IdealCoalescer.<RuntimeException>sneakyThrow(wrapper.getCause());
        }
    }

    /** 실행자가 받은 것과 같은 객체를 타입에 상관없이 그대로 던진다. */
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T sneakyThrow(Throwable t) throws T {
        throw (T) t;
    }
}
