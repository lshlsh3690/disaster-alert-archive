package com.disaster.alert.alertapi.global.translation.experiment;

import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlertTranslationId;
import org.openjdk.jmh.annotations.AuxCounters;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.ThreadParams;

import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

/**
 * 빈 작업을 넣고 잰 코알레서 자체의 처리량. 점수는 전 스레드 합산 호출 수/us 다.
 *
 * <p>{@code executed}·{@code joined} 는 호출이 work 를 직접 실행했는지, 남의 결과에 합류했는지를
 * 센 값이다. 판별 비용(필드 쓰기·읽기)은 세 구현에 똑같이 붙는다.
 */
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(5)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
public class CoalescerThroughputBenchmark {

    @State(Scope.Benchmark)
    public static class Shared {
        @Param({"IMPROVED", "SYNCHRONIZED", "CONCURRENT_HASH_MAP"})
        public Impl impl;

        @Param({"SAME", "DISTINCT"})
        public KeyMode keys;

        Coalescer<DisasterAlertTranslationId, String> coalescer;

        @Setup(Level.Trial)
        public void setUp() {
            coalescer = impl.create();
        }
    }

    @State(Scope.Thread)
    public static class Caller {
        DisasterAlertTranslationId key;
        Callable<String> work;
        /** work 는 실행자 스레드에서 돌기 때문에 스레드 지역 필드면 충분하다. */
        boolean ran;

        @Setup(Level.Trial)
        public void setUp(Shared shared, ThreadParams threads) {
            key = shared.keys.keyFor(threads.getThreadIndex());
            work = () -> {
                ran = true;
                return "translated";
            };
        }
    }

    @State(Scope.Thread)
    @AuxCounters(AuxCounters.Type.EVENTS)
    public static class Counts {
        public long executed;
        public long joined;

        @Setup(Level.Iteration)
        public void reset() {
            executed = 0;
            joined = 0;
        }
    }

    @Benchmark
    @Threads(1)
    public String threads01(Shared shared, Caller caller, Counts counts) throws Exception {
        return call(shared, caller, counts);
    }

    @Benchmark
    @Threads(4)
    public String threads04(Shared shared, Caller caller, Counts counts) throws Exception {
        return call(shared, caller, counts);
    }

    @Benchmark
    @Threads(16)
    public String threads16(Shared shared, Caller caller, Counts counts) throws Exception {
        return call(shared, caller, counts);
    }

    @Benchmark
    @Threads(64)
    public String threads64(Shared shared, Caller caller, Counts counts) throws Exception {
        return call(shared, caller, counts);
    }

    private static String call(Shared shared, Caller caller, Counts counts) throws Exception {
        caller.ran = false;
        String result = shared.coalescer.coalesce(caller.key, caller.work);
        if (caller.ran) {
            counts.executed++;
        } else {
            counts.joined++;
        }
        return result;
    }
}
