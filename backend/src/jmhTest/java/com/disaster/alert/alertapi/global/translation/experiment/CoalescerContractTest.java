package com.disaster.alert.alertapi.global.translation.experiment;

import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 세 구현이 모두 통과해야 하는 공통 계약. */
@Timeout(30)
class CoalescerContractTest {

    private static final int JOINERS = 8;

    /** 모두 같은 hashCode — 같은 bin 에 몰려도 서로 막지 않는지 본다. */
    private record CollidingKey(String name) {
        @Override
        public int hashCode() {
            return 1;
        }
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void 같은_키의_동시_호출은_work를_한_번만_실행하고_결과를_공유한다(Impl impl) throws Exception {
        Coalescer<String, Object> coalescer = impl.create();
        CountDownLatch workStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger executions = new AtomicInteger();
        Object value = new Object();
        Callable<Object> work = () -> {
            executions.incrementAndGet();
            workStarted.countDown();
            release.await(5, TimeUnit.SECONDS);
            return value;
        };

        Callers.Running<Object> executor = Callers.start(() -> coalescer.coalesce("k", work));
        assertTrue(workStarted.await(5, TimeUnit.SECONDS));
        List<Callers.Running<Object>> joiners = new ArrayList<>();
        for (int i = 0; i < JOINERS; i++) {
            joiners.add(Callers.startAndAwaitParked(() -> coalescer.coalesce("k", work)));
        }
        release.countDown();

        assertSame(value, executor.result());
        for (Callers.Running<Object> joiner : joiners) {
            assertSame(value, joiner.result());
        }
        assertEquals(1, executions.get());
    }

    static Stream<Arguments> failures() {
        List<Supplier<Throwable>> kinds = List.of(
                () -> new IOException("checked"),
                () -> new IllegalStateException("unchecked"),
                () -> new StackOverflowError("error"),
                () -> new CancellationException("cancel"));
        return Stream.of(Impl.values())
                .flatMap(impl -> kinds.stream().map(kind -> Arguments.of(impl, kind.get())));
    }

    // work 가 CompletionException 을 던지는 경우는 구현마다 갈려서 CoalescerEdgeCaseProbeTest 에 있다.
    @ParameterizedTest(name = "{0} {1}")
    @MethodSource("failures")
    void work의_실패는_합류자에게도_같은_객체로_전파된다(Impl impl, Throwable boom) throws Exception {
        Coalescer<String, String> coalescer = impl.create();
        CountDownLatch workStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Callable<String> work = () -> {
            workStarted.countDown();
            release.await(5, TimeUnit.SECONDS);
            if (boom instanceof Error error) {
                throw error;
            }
            throw (Exception) boom;
        };

        Callers.Running<String> executor = Callers.start(() -> coalescer.coalesce("k", work));
        assertTrue(workStarted.await(5, TimeUnit.SECONDS));
        Callers.Running<String> joiner = Callers.startAndAwaitParked(
                () -> coalescer.coalesce("k", () -> "실행되면 안 됨"));
        release.countDown();

        assertSame(boom, executor.failure());
        assertSame(boom, joiner.failure());
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void 끝난_키는_성공이든_실패든_제거돼_다음_호출이_새로_실행한다(Impl impl) throws Exception {
        Coalescer<String, String> coalescer = impl.create();

        assertEquals("첫째", coalescer.coalesce("k", () -> "첫째"));
        assertEquals("둘째", coalescer.coalesce("k", () -> "둘째"));
        assertThrows(IllegalStateException.class, () -> coalescer.coalesce("k", () -> {
            throw new IllegalStateException("일시 오류");
        }));
        assertThrows(AssertionError.class, () -> coalescer.coalesce("k", () -> {
            throw new AssertionError("Error");
        }));
        assertEquals("재시도", coalescer.coalesce("k", () -> "재시도"));
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void 서로_다른_키는_hash가_충돌해도_서로_막지_않는다(Impl impl) throws Exception {
        Coalescer<CollidingKey, String> coalescer = impl.create();
        CountDownLatch workStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Callable<String> slow = () -> {
            workStarted.countDown();
            release.await(10, TimeUnit.SECONDS);
            return "느림";
        };

        Callers.Running<String> executor = Callers.start(() -> coalescer.coalesce(new CollidingKey("a"), slow));
        assertTrue(workStarted.await(5, TimeUnit.SECONDS));
        Callers.Running<String> joiner = Callers.startAndAwaitParked(
                () -> coalescer.coalesce(new CollidingKey("a"), slow));

        // a 의 work 와 합류자가 대기 중인 상태에서 b 는 끝나야 한다.
        assertEquals("빠름", Callers.start(() -> coalescer.coalesce(new CollidingKey("b"), () -> "빠름")).result());

        release.countDown();
        assertEquals("느림", executor.result());
        assertEquals("느림", joiner.result());
    }

    @ParameterizedTest
    @EnumSource(Impl.class)
    void 경합이_심해도_같은_키의_work는_겹쳐_실행되지_않고_남의_키_결과를_받지_않는다(Impl impl) throws Exception {
        Coalescer<Integer, Integer> coalescer = impl.create();
        int keys = 4;
        AtomicIntegerArray running = new AtomicIntegerArray(keys);
        AtomicInteger violations = new AtomicInteger();
        List<Callers.Running<Void>> threads = new ArrayList<>();
        for (int t = 0; t < 16; t++) {
            threads.add(Callers.start(() -> {
                for (int i = 0; i < 5_000; i++) {
                    int key = ThreadLocalRandom.current().nextInt(keys);
                    try {
                        int got = coalescer.coalesce(key, () -> {
                            if (running.incrementAndGet(key) != 1) {
                                violations.incrementAndGet();
                            }
                            Thread.yield();
                            running.decrementAndGet(key);
                            if (ThreadLocalRandom.current().nextInt(10) == 0) {
                                throw new IllegalStateException("무작위 실패");
                            }
                            return key;
                        });
                        if (got != key) {
                            violations.incrementAndGet();
                        }
                    } catch (IllegalStateException e) {
                        if (!"무작위 실패".equals(e.getMessage())) {
                            throw e;
                        }
                    }
                }
                return null;
            }));
        }
        for (Callers.Running<Void> thread : threads) {
            thread.result();
        }
        assertEquals(0, violations.get());
    }
}
