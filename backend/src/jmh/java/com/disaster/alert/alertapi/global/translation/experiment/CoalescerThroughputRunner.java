package com.disaster.alert.alertapi.global.translation.experiment;

import org.openjdk.jmh.results.RunResult;
import org.openjdk.jmh.results.format.ResultFormatType;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.ChainedOptionsBuilder;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JMH 를 fork 1 로 여러 번(패스) 돌리고, 패스마다 구현 순서를 바꿔 세 구현을 번갈아 잰다.
 * 조건마다 JVM 을 패스 수만큼 새로 띄우므로 fork N 과 JVM 수는 같고, 시간에 따른 PC 상태 변화가
 * 한 구현에 몰리지 않는다. 판정은 같은 (스레드 수, 키 방식) 안의 각 구현 대 ConcurrentHashMap 만 낸다 —
 * 패스별 점수의 범위(최소~최대)가 겹치지 않을 때만 우위/열세다.
 *
 * <p>인수: 패스 수, 결과 폴더, ["quick" — 동작 확인용 짧은 설정, 수치 무효]
 */
public final class CoalescerThroughputRunner {

    private static final String[][] ORDERS = {
            
            {"IMPROVED", "SYNCHRONIZED", "CONCURRENT_HASH_MAP"}, {"SYNCHRONIZED", "CONCURRENT_HASH_MAP", "IMPROVED"}, {"CONCURRENT_HASH_MAP", "IMPROVED", "SYNCHRONIZED"},
            {"CONCURRENT_HASH_MAP", "SYNCHRONIZED", "IMPROVED"}, {"IMPROVED", "CONCURRENT_HASH_MAP", "SYNCHRONIZED"}, {"SYNCHRONIZED", "IMPROVED", "CONCURRENT_HASH_MAP"}};

    private static final class Samples {
        final List<Double> scores = new ArrayList<>();
        double executed;
        double joined;
    }

    private CoalescerThroughputRunner() {
    }

    public static void main(String[] args) throws Exception {
        int passes = Integer.parseInt(args[0]);
        Path dir = Path.of(args[1]);
        boolean quick = args.length > 2 && args[2].equals("quick");
        Files.createDirectories(dir);

        Map<String, Map<Impl, Samples>> conditions = new LinkedHashMap<>();
        for (int pass = 0; pass < passes; pass++) {
            String[] order = ORDERS[pass % ORDERS.length];
            System.out.println("=== pass " + (pass + 1) + "/" + passes + " order=" + Arrays.toString(order));
            collect(conditions, run(order, dir.resolve("pass-" + (pass + 1) + ".json"), quick));
        }
        String table = table(conditions, passes, quick);
        System.out.println(table);
        Path target = dir.resolve("throughput.md");
        Files.writeString(target, table, StandardCharsets.UTF_8);
        System.out.println("저장: " + target);
    }

    private static Iterable<RunResult> run(String[] order, Path json, boolean quick) throws Exception {
        ChainedOptionsBuilder options = new OptionsBuilder()
                .include(CoalescerThroughputBenchmark.class.getSimpleName())
                .param("impl", order)
                .forks(1)
                .shouldFailOnError(true) // 오류가 하나라도 나면 전체 실패 — 결과가 나왔다면 오류 0
                .resultFormat(ResultFormatType.JSON)
                .result(json.toString());
        if (quick) {
            options.warmupIterations(0).measurementIterations(1).measurementTime(TimeValue.milliseconds(100));
        }
        return new Runner(options.build()).run();
    }

    private static void collect(Map<String, Map<Impl, Samples>> conditions, Iterable<RunResult> results) {
        for (RunResult result : results) {
            String condition = "| " + result.getParams().getThreads() + " | " + result.getParams().getParam("keys");
            Samples samples = conditions
                    .computeIfAbsent(condition, k -> new EnumMap<>(Impl.class))
                    .computeIfAbsent(Impl.valueOf(result.getParams().getParam("impl")), k -> new Samples());
            samples.scores.add(result.getPrimaryResult().getScore());
            samples.executed += result.getSecondaryResults().get("executed").getScore();
            samples.joined += result.getSecondaryResults().get("joined").getScore();
        }
    }

    private static String table(Map<String, Map<Impl, Samples>> conditions, int passes, boolean quick) {
        StringBuilder out = new StringBuilder();
        if (quick) {
            out.append("**동작 확인용 실행 결과다. 수치를 인용하지 말 것.**\n\n");
        }
        out.append("패스 ").append(passes).append("회, 단위 ops/us(전 스레드 합산).\n\n");
        out.append("| 스레드 | 키 | 구현 | 중앙값 | 최소 | 최대 | 합류 비율 | ConcurrentHashMap 대비(중앙값) | 판정 |\n");
        out.append("|---|---|---|---|---|---|---|---|---|\n");
        conditions.keySet().stream()
                .sorted((a, b) -> Integer.compare(threadsOf(a), threadsOf(b)) != 0
                        ? Integer.compare(threadsOf(a), threadsOf(b)) : a.compareTo(b))
                .forEach(condition -> {
                    Map<Impl, Samples> byImpl = conditions.get(condition);
                    byImpl.forEach((impl, s) -> out.append(row(condition, impl, s, byImpl.get(Impl.CONCURRENT_HASH_MAP), quick)));
                });
        return out.toString();
    }

    private static int threadsOf(String condition) {
        return Integer.parseInt(condition.split("\\|")[1].trim());
    }

    private static String row(String condition, Impl impl, Samples s, Samples base, boolean quick) {
        String ratio = "-";
        String verdict = "-";
        if (impl != Impl.CONCURRENT_HASH_MAP) {
            ratio = String.format("%.3f", median(s.scores) / median(base.scores));
            verdict = quick ? "판정 안 함" : verdict(impl, s.scores, base.scores);
        }
        return String.format("%s | %s | %.3f | %.3f | %.3f | %.1f%% | %s | %s |%n",
                condition, impl, median(s.scores), Collections.min(s.scores), Collections.max(s.scores),
                100 * s.joined / (s.executed + s.joined), ratio, verdict);
    }

    private static String verdict(Impl impl, List<Double> mine, List<Double> base) {
        if (Collections.min(mine) > Collections.max(base)) {
            return impl + " 우위";
        }
        if (Collections.max(mine) < Collections.min(base)) {
            return impl + " 열세";
        }
        return "차이 판단 불가";
    }

    private static double median(List<Double> values) {
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int n = sorted.size();
        return n % 2 == 1 ? sorted.get(n / 2) : (sorted.get(n / 2 - 1) + sorted.get(n / 2)) / 2;
    }
}
