package com.disaster.alert.alertapi.global.translation.experiment;

import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlertTranslationId;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * work 가 200ms 걸리는 상황의 총 소요 시간과 p95 (JMH 없이).
 *
 * <p>한 라운드는 호출 N개를 한꺼번에 내보내는 것이다. 지연은 라운드 출발부터 그 호출이 끝날 때까지
 * (풀 대기 포함), 총 소요는 라운드마다 마지막 호출이 끝난 시간이다. 시간에 따른 PC 상태 변화가
 * 한 구현에 몰리지 않도록 라운드마다 구현 순서를 돌려 가며 섞어 잰다.
 */
public final class CoalescerLatencySimulation {

    private static final long WORK_MILLIS = 200;
    private static final int[] CALLERS = {1, 4, 16, 64};

    private enum PoolMode {
        /** 호출마다 스레드가 하나씩 있다(웹 요청 스레드에 가깝다). */
        DIRECT,
        /** AsyncConfig.translationExecutor 와 같은 설정: core 5, max 10, queue 100. */
        TRANSLATION_POOL;

        ThreadPoolExecutor newPool(int callers) {
            int core = this == DIRECT ? callers : 5;
            int max = this == DIRECT ? callers : 10;
            ThreadPoolExecutor pool = new ThreadPoolExecutor(
                    core, max, 60, TimeUnit.SECONDS, new LinkedBlockingQueue<>(100));
            pool.prestartAllCoreThreads();
            return pool;
        }
    }

    private static final class Samples {
        final List<Long> latencies = new ArrayList<>();
        /** 라운드별 총 소요(마지막 호출이 끝난 시간). */
        final List<Long> rounds = new ArrayList<>();
        int executed;
    }

    private CoalescerLatencySimulation() {
    }

    public static void main(String[] args) throws Exception {
        int rounds = Integer.parseInt(args[0]);
        StringBuilder out = new StringBuilder();
        out.append("work=").append(WORK_MILLIS).append("ms, 라운드=").append(rounds).append("\n\n");
        out.append("총 소요는 라운드별 값의 중앙값(최소~최대), p95 는 모든 라운드의 호출 지연에서 구한다.\n\n");
        out.append("| 실행 풀 | 호출 수 | 키 | 구현 | 총 소요 ms 중앙값 | 최소 | 최대 | p95 ms | 실행 횟수 | 합류 횟수 | 총 소요 ConcurrentHashMap 대비 | p95 ConcurrentHashMap 대비 |\n");
        out.append("|---|---|---|---|---|---|---|---|---|---|---|---|\n");
        for (PoolMode mode : PoolMode.values()) {
            for (int callers : CALLERS) {
                for (KeyMode keys : KeyMode.values()) {
                    append(out, mode, callers, keys, measure(mode, callers, keys, rounds));
                    System.out.println("완료: " + mode + " " + callers + " " + keys);
                }
            }
        }
        System.out.println(out);
        Path target = Path.of(args[1]);
        Files.createDirectories(target.getParent());
        Files.writeString(target, out, StandardCharsets.UTF_8);
        System.out.println("저장: " + target);
    }

    private static Map<Impl, Samples> measure(PoolMode mode, int callers, KeyMode keys, int rounds)
            throws Exception {
        Map<Impl, Samples> samples = new EnumMap<>(Impl.class);
        Map<Impl, Coalescer<DisasterAlertTranslationId, String>> coalescers = new EnumMap<>(Impl.class);
        for (Impl impl : Impl.values()) {
            samples.put(impl, new Samples());
            coalescers.put(impl, impl.create());
        }
        ThreadPoolExecutor pool = mode.newPool(callers);
        try {
            // 처음 도는 구현만 클래스 로딩 비용을 떠안지 않도록 기록하지 않는 라운드를 먼저 돈다.
            for (Impl impl : Impl.values()) {
                runRound(pool, coalescers.get(impl), callers, keys, new Samples());
            }
            for (int round = 0; round < rounds; round++) {
                for (int i = 0; i < Impl.values().length; i++) {
                    Impl impl = Impl.values()[(round + i) % Impl.values().length];
                    runRound(pool, coalescers.get(impl), callers, keys, samples.get(impl));
                }
            }
        } finally {
            pool.shutdownNow();
        }
        return samples;
    }

    private static void runRound(ThreadPoolExecutor pool, Coalescer<DisasterAlertTranslationId, String> coalescer,
                                 int callers, KeyMode keys, Samples samples) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger executed = new AtomicInteger();
        List<Future<Long>> finishedAt = new ArrayList<>(callers);
        for (int caller = 0; caller < callers; caller++) {
            DisasterAlertTranslationId key = keys.keyFor(caller);
            finishedAt.add(pool.submit(() -> {
                start.await();
                coalescer.coalesce(key, () -> {
                    executed.incrementAndGet();
                    Thread.sleep(WORK_MILLIS);
                    return "translated";
                });
                return System.nanoTime();
            }));
        }
        long startedAt = System.nanoTime();
        start.countDown();
        long slowest = 0;
        for (Future<Long> future : finishedAt) {
            long latency = future.get(60, TimeUnit.SECONDS) - startedAt;
            samples.latencies.add(latency);
            slowest = Math.max(slowest, latency);
        }
        samples.rounds.add(slowest);
        samples.executed += executed.get();
    }

    private static void append(StringBuilder out, PoolMode mode, int callers, KeyMode keys,
                               Map<Impl, Samples> samples) {
        Samples base = samples.get(Impl.CONCURRENT_HASH_MAP);
        samples.forEach((impl, s) -> out.append(String.format(
                "| %s | %d | %s | %s | %.1f | %.1f | %.1f | %.1f | %d | %d | %s | %s |%n",
                mode, callers, keys, impl, median(s.rounds) / 1e6,
                Collections.min(s.rounds) / 1e6, Collections.max(s.rounds) / 1e6, p95(s) / 1e6,
                s.executed, s.latencies.size() - s.executed,
                impl == Impl.CONCURRENT_HASH_MAP ? "-" : String.format("%.3f", (double) median(s.rounds) / median(base.rounds)),
                impl == Impl.CONCURRENT_HASH_MAP ? "-" : String.format("%.3f", (double) p95(s) / p95(base)))));
    }

    private static long median(List<Long> values) {
        List<Long> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int n = sorted.size();
        return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2;
    }

    /** nearest-rank 방식. */
    private static long p95(Samples samples) {
        List<Long> sorted = new ArrayList<>(samples.latencies);
        Collections.sort(sorted);
        return sorted.get((int) Math.ceil(sorted.size() * 0.95) - 1);
    }
}
