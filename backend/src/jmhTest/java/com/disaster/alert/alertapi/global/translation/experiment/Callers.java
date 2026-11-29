package com.disaster.alert.alertapi.global.translation.experiment;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

/** 테스트에서 호출자 스레드를 띄우는 도우미. 스레드는 daemon 이라 멈춰 있어도 JVM 종료를 막지 않는다. */
final class Callers {

    record Running<T>(Thread thread, FutureTask<T> task) {

        T result() throws Exception {
            return task.get(5, TimeUnit.SECONDS);
        }

        Throwable failure() {
            return assertThrows(ExecutionException.class, () -> task.get(5, TimeUnit.SECONDS)).getCause();
        }
    }

    private Callers() {
    }

    static <T> Running<T> start(Callable<T> call) {
        FutureTask<T> task = new FutureTask<>(call);
        Thread thread = new Thread(task, "caller");
        thread.setDaemon(true);
        thread.start();
        return new Running<>(thread, task);
    }

    /** 시간 제한 없는 대기(합류의 join)에 들어간 것을 확인한 뒤 돌려준다. sleep 으로 짐작하지 않는다. */
    static <T> Running<T> startAndAwaitParked(Callable<T> call) throws TimeoutException {
        Running<T> running = start(call);
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (running.thread().getState() != Thread.State.WAITING) {
            if (running.task().isDone()) {
                fail("합류해서 기다려야 하는 호출이 먼저 끝났다");
            }
            if (System.nanoTime() > deadline) {
                throw new TimeoutException("합류 대기에 들어가지 않았다");
            }
            Thread.onSpinWait();
        }
        return running;
    }
}
