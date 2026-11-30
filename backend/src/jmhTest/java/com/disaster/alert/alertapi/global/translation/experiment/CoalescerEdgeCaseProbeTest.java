package com.disaster.alert.alertapi.global.translation.experiment;

import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.concurrent.Callable;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 구현끼리 <b>다르게 동작하는</b> 경계 상황을 있는 그대로 고정한다. 기대값 열이 곧 결과 표다 —
 * 여기서 통과한다는 것은 "결함이 없다"가 아니라 "적힌 대로 동작한다"는 뜻이다.
 */
@Timeout(30)
class CoalescerEdgeCaseProbeTest {

    @ParameterizedTest(name = "{0}: 합류자가 같은 객체를 받는가={1}")
    @CsvSource({"IMPROVED, true", "SYNCHRONIZED, false", "CONCURRENT_HASH_MAP, false"})
    void work가_CompletionException을_던질_때(Impl impl, boolean sameInstance) throws Exception {
        Coalescer<String, String> coalescer = impl.create();
        CountDownLatch workStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        IllegalStateException cause = new IllegalStateException("원인");
        CompletionException boom = new CompletionException(cause);
        Callable<String> work = () -> {
            workStarted.countDown();
            release.await(5, TimeUnit.SECONDS);
            throw boom;
        };

        Callers.Running<String> executor = Callers.start(() -> coalescer.coalesce("k", work));
        assertTrue(workStarted.await(5, TimeUnit.SECONDS));
        Callers.Running<String> joiner = Callers.startAndAwaitParked(() -> coalescer.coalesce("k", work));
        release.countDown();

        assertSame(boom, executor.failure());
        // false 인 구현은 한 겹이 벗겨져 원인 예외(다른 타입)를 받는다.
        assertSame(sameInstance ? boom : cause, joiner.failure());
    }

    @ParameterizedTest(name = "{0}: 합류자가 같은 객체를 받는가={1}")
    @CsvSource({"IMPROVED, true", "SYNCHRONIZED, false", "CONCURRENT_HASH_MAP, false"})
    void work가_Exception도_Error도_아닌_Throwable을_던질_때(Impl impl, boolean sameInstance) throws Exception {
        Coalescer<String, String> coalescer = impl.create();
        CountDownLatch workStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Throwable boom = new Throwable("날 Throwable");
        Callable<String> work = () -> {
            workStarted.countDown();
            release.await(5, TimeUnit.SECONDS);
            throw CoalescerEdgeCaseProbeTest.<RuntimeException>sneaky(boom);
        };

        Callers.Running<String> executor = Callers.start(() -> coalescer.coalesce("k", work));
        assertTrue(workStarted.await(5, TimeUnit.SECONDS));
        Callers.Running<String> joiner = Callers.startAndAwaitParked(() -> coalescer.coalesce("k", work));
        release.countDown();

        assertSame(boom, executor.failure());
        Throwable received = joiner.failure();
        if (sameInstance) {
            assertSame(boom, received);
        } else {
            // false 인 구현은 CompletionException 으로 감싼 것(다른 타입)을 받는다.
            assertInstanceOf(CompletionException.class, received);
            assertSame(boom, received.getCause());
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> T sneaky(Throwable t) throws T {
        throw (T) t;
    }

    /** 지정한 스레드가 다음에 hashCode 를 부를 때(= 맵에서 제거하기 직전) 멈춰 세우는 키. */
    private static final class PausingKey {
        final CountDownLatch removing = new CountDownLatch(1);
        final CountDownLatch resume = new CountDownLatch(1);
        volatile Thread pauseThread;

        @Override
        public int hashCode() {
            if (Thread.currentThread() == pauseThread) {
                pauseThread = null;
                removing.countDown();
                try {
                    resume.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return 1;
        }
    }

    // SYNCHRONIZED 는 hashCode 를 잠금 안에서 부르므로 이 방법으로는 같은 틈을 벌릴 수 없어 대상에서 뺐다.
    @ParameterizedTest(name = "{0}: 실패를 본 합류자의 즉시 재호출 결과={1}")
    @CsvSource({"IMPROVED, 새로 실행", "CONCURRENT_HASH_MAP, 지난 실패"})
    void 실패를_본_합류자가_바로_다시_부를_때(Impl impl, String expected) throws Exception {
        Coalescer<PausingKey, String> coalescer = impl.create();
        PausingKey key = new PausingKey();
        CountDownLatch workStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        Callers.Running<String> executor = Callers.start(() -> coalescer.coalesce(key, () -> {
            workStarted.countDown();
            release.await(5, TimeUnit.SECONDS);
            key.pauseThread = Thread.currentThread();
            throw new IllegalStateException("지난 실패");
        }));
        assertTrue(workStarted.await(5, TimeUnit.SECONDS));
        Callers.Running<String> joiner = Callers.startAndAwaitParked(() -> {
            try {
                return coalescer.coalesce(key, () -> "실행되면 안 됨");
            } catch (IllegalStateException first) {
                try {
                    return coalescer.coalesce(key, () -> "새로 실행");
                } catch (IllegalStateException second) {
                    return second.getMessage();
                }
            }
        });
        release.countDown();
        assertTrue(key.removing.await(5, TimeUnit.SECONDS));
        try {
            // CONCURRENT_HASH_MAP 은 이미 완료한 상태라 실행자가 멈춰 있는 동안 합류자가 재호출까지 마친다.
            joiner.task().get(2, TimeUnit.SECONDS);
        } catch (TimeoutException stillWaiting) {
            // IMPROVED 는 제거 전에는 완료하지 않으므로 합류자가 아직 기다리는 것이 정상이다.
        }
        key.resume.countDown();

        assertEquals(expected, joiner.result());
        assertInstanceOf(IllegalStateException.class, executor.failure());
    }

    @ParameterizedTest(name = "{0}: 재진입을 예외로 끊는가={1}")
    @CsvSource({"IMPROVED, true", "SYNCHRONIZED, false", "CONCURRENT_HASH_MAP, false"})
    void work_안에서_같은_키를_다시_부를_때(Impl impl, boolean failsFast) throws Exception {
        Coalescer<String, String> coalescer = impl.create();
        Callers.Running<String> call = Callers.start(
                () -> coalescer.coalesce("k", () -> coalescer.coalesce("k", () -> "안쪽")));

        if (failsFast) {
            assertInstanceOf(IllegalStateException.class, call.failure());
        } else {
            // 자기 자신을 기다려 끝나지 않는다. 스레드는 daemon 이라 남겨 둔다.
            assertThrows(TimeoutException.class, () -> call.task().get(500, TimeUnit.MILLISECONDS));
        }
    }
}
