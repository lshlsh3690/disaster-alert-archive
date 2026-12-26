package com.disaster.alert.alertapi.domain.event.comparison;

import com.disaster.alert.alertapi.domain.event.comparison.CandidateModels.Model;
import com.disaster.alert.alertapi.domain.event.comparison.CandidateModels.Provider;
import com.disaster.alert.alertapi.domain.event.judge.JudgePromptBridge;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/**
 * 판사·폴백 후보 비교 도구. {@code backend/} 에서 실행한다.
 *
 * <p>{@code plan} 은 문제 수와 예상 비용만 출력한다(기본). {@code run} 은 모델을 부르고, {@code report} 는 저장된 결과를 센다.
 * 유료 모델은 {@code --confirm-paid} 가 없으면 부르지 않는다. 키는 환경변수 OPENAI_API_KEY 에서만 읽는다.
 */
public class ModelComparisonRunner {

    private static final List<String> OPTIONS = List.of("role", "models", "runs", "out", "max-usd", "confirm-paid");

    // 한글 위주 프롬프트의 글자당 토큰. 예상 비용에만 쓰고, 실제 비용은 응답의 usage 로 센다.
    private static final double TOKENS_PER_CHAR = 0.7;
    private static final int REQUIRED_RUNS = 3;
    private static final int JUDGE_MAX_TOKENS = 5;       // 운영 판사와 같다
    private static final int FALLBACK_MAX_TOKENS = 100; // 운영 폴백은 상한이 없다. 설명 뒤의 NONE 이 잘려 답이 뒤집히지 않게 넉넉히 둔다

    private final Path out;
    private final ComparisonInputs inputs;
    private final ResultStore store;

    ModelComparisonRunner(Path labels, Path snapshot, Path out) throws IOException {
        this.out = out;
        this.inputs = new ComparisonInputs(labels, snapshot);
        this.store = new ResultStore(out);
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> options = new HashMap<>();
        String command = "plan";
        for (String arg : args) {
            if (arg.startsWith("--")) {
                String[] kv = arg.substring(2).split("=", 2);
                // 오타 난 옵션이 무시되면 고르지 않은 유료 모델까지 돈다
                if (!OPTIONS.contains(kv[0])) {
                    throw new IllegalArgumentException("모르는 옵션: " + arg);
                }
                options.put(kv[0], kv.length == 2 ? kv[1] : "true");
            } else {
                command = arg;
            }
        }
        ModelComparisonRunner runner = new ModelComparisonRunner(
                Path.of("evaluation/datasets/cluster-eval-2026-11.json"),
                Path.of("evaluation/datasets/model-comparison-input.json"),
                Path.of(options.getOrDefault("out", "evaluation/results/model-comparison")));
        List<Role> roles = options.containsKey("role")
                ? List.of(Role.valueOf(options.get("role").toUpperCase()))
                : List.of(Role.values());
        int runs = Integer.parseInt(options.getOrDefault("runs", "3"));
        String models = options.get("models");
        Function<Role, List<Model>> selection = role -> models == null
                ? CandidateModels.defaults(role)
                : Arrays.stream(models.split(",")).map(CandidateModels::of).toList();

        switch (command) {
            case "plan" -> runner.plan(roles, selection, runs);
            case "run" -> {
                runner.plan(roles, selection, runs);
                boolean paid = roles.stream().flatMap(r -> selection.apply(r).stream())
                        .anyMatch(m -> m.provider() != Provider.LOCAL);
                if (paid && !"true".equals(options.get("confirm-paid"))) {
                    System.out.println("유료 모델이 있어 부르지 않았습니다. 비용을 확인한 뒤 --confirm-paid 를 붙이세요.");
                    return;
                }
                double cap = Double.parseDouble(options.getOrDefault("max-usd", "8"));
                runner.run(roles, selection, runs, ModelComparisonRunner::caller, cap);
                runner.report(roles);
            }
            case "report" -> runner.report(roles);
            default -> throw new IllegalArgumentException("plan, run, report 중 하나: " + command);
        }
    }

    private static ModelCaller caller(Model model) {
        return switch (model.provider()) {
            case OPENAI -> new OpenAiCompatibleCaller(model, "https://api.openai.com", env("OPENAI_API_KEY"));
            case LOCAL -> new OpenAiCompatibleCaller(model, env("LOCAL_LLM_URL"), null);
        };
    }

    private static String env(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("환경변수 " + name + " 가 없습니다.");
        }
        return value;
    }

    void plan(List<Role> roles, Function<Role, List<Model>> selection, int runs) {
        double total = 0;
        for (Role role : roles) {
            List<Case> cases = inputs.cases(role);
            long inputTokens = Math.round(cases.stream().mapToInt(c -> c.prompt().length()).sum() * TOKENS_PER_CHAR);
            System.out.printf(Locale.ROOT, "%s: 문제 %d개(SAME %d, DIFF %d, 탈락 판단용 %d), %d회%n", role, cases.size(),
                    cases.stream().filter(c -> c.label() == Answer.SAME).count(),
                    cases.stream().filter(c -> c.label() == Answer.DIFF).count(),
                    cases.stream().filter(Case::decisive).count(), runs);
            for (Model model : selection.apply(role)) {
                double usd = model.cost(inputTokens, (long) cases.size() * maxTokens(role)) * runs;
                total += usd;
                System.out.printf(Locale.ROOT, "  %-18s 호출 %d, 예상 $%.3f%n", model.id(), cases.size() * runs, usd);
            }
        }
        System.out.printf(Locale.ROOT, "예상 합계 $%.2f (글자당 %.1f 토큰으로 어림)%n", total, TOKENS_PER_CHAR);
    }

    private static int maxTokens(Role role) {
        return role == Role.JUDGE ? JUDGE_MAX_TOKENS : FALLBACK_MAX_TOKENS;
    }

    private static Answer parse(Role role, String raw) {
        if (role == Role.FALLBACK) {
            try {
                return ComparisonInputs.parseFallback(raw);
            } catch (NumberFormatException e) { // 운영 파서는 int 를 넘는 숫자에서 예외를 던진다. 요금을 낸 답은 저장한다
                return Answer.FORMAT_FAILURE;
            }
        }
        return Answer.valueOf(JudgePromptBridge.parse(raw).name());
    }

    /**
     * 빠진 호출만 채운다. 결과 폴더에 쌓인 비용(이번에 고른 모델·회차)이 상한을 넘으면 멈춘다.
     * 회차를 먼저 돌아, 도중에 멈춰도 모든 모델의 1회차가 남는다.
     */
    void run(List<Role> roles, Function<Role, List<Model>> selection, int runs,
             Function<Model, ModelCaller> callers, double maxUsd) throws Exception {
        double spent = 0;
        Map<String, ModelCaller> created = new HashMap<>();
        // 키가 빠진 모델 때문에 도중에 멈추지 않게 호출 객체를 먼저 다 만든다
        for (Role role : roles) {
            for (Model model : selection.apply(role)) {
                created.computeIfAbsent(model.id(), id -> callers.apply(model));
            }
        }
        // 다시 실행해도 상한이 처음부터 세지 않게 저장된 비용부터 더한다
        for (int run = 1; run <= runs; run++) {
            for (Role role : roles) {
                for (Model model : selection.apply(role)) {
                    spent += store.read(role, model.id(), run).values().stream()
                            .mapToDouble(row -> model.cost(row.inputTokens(), row.outputTokens())).sum();
                }
            }
        }
        for (int run = 1; run <= runs; run++) {
            for (Role role : roles) {
                List<Case> cases = inputs.cases(role);
                for (Model model : selection.apply(role)) {
                    Map<String, ResultStore.Row> done = store.read(role, model.id(), run);
                    System.out.printf("%s %s %d회차: 저장된 %d/%d%n", role, model.id(), run, done.size(), cases.size());
                    for (Case c : cases) {
                        String hash = ResultStore.hash(c.prompt());
                        ResultStore.Row saved = done.get(c.id());
                        if (saved != null) {
                            if (!saved.promptHash().equals(hash)) {
                                throw new IllegalStateException("저장된 결과와 프롬프트가 다릅니다. --out 을 새 폴더로 하세요: " + c.id());
                            }
                            continue;
                        }
                        if (spent >= maxUsd) {
                            throw new IllegalStateException("비용 상한 $" + maxUsd + " 에 닿아 멈춥니다.");
                        }
                        ModelCaller.Reply reply = created.get(model.id()).call(c.prompt(), maxTokens(role));
                        spent += model.cost(reply.inputTokens(), reply.outputTokens());
                        store.append(role, model.id(), run, new ResultStore.Row(c.id(), parse(role, reply.text()),
                                reply.text(), reply.inputTokens(), reply.outputTokens(), reply.temperatureOmitted(), hash));
                    }
                }
            }
        }
        System.out.printf(Locale.ROOT, "저장된 것까지 누적 비용 약 $%.3f%n", spent);
    }

    /** 저장된 결과로 표를 만들어 {@code report.md} 에 쓴다. 다 채워지지 않은 회차는 세지 않는다. */
    String report(List<Role> roles) throws IOException {
        StringBuilder md = new StringBuilder("# 판사·폴백 후보 비교 결과\n");
        for (Role role : roles) {
            List<Case> decisive = inputs.cases(role).stream().filter(Case::decisive).toList();
            Model baseline = CandidateModels.baseline(role);
            List<Map<String, ResultStore.Row>> baseRuns =
                    List.copyOf(completeRuns(role, baseline.id(), decisive).values());
            md.append("\n## ").append(role).append(" (기준선 ").append(baseline.id()).append(")\n\n");
            if (baseRuns.isEmpty()) {
                md.append("기준선의 끝난 회차가 없어 세지 않았습니다.\n");
                continue;
            }
            Map<String, Boolean> baseCorrect = new LinkedHashMap<>();
            for (Case c : decisive) {
                baseCorrect.put(c.id(), Scorer.majorityCorrect(c.label(),
                        baseRuns.stream().map(r -> r.get(c.id()).answer()).toList()));
            }
            md.append("| 모델 | 회차 | 같은 사건 | 다른 사건 | 균형 정확도 | UNSURE | 형식 실패 | 순손실(같은/다른) | 1회 비용 | 탈락 |\n")
                    .append("|---|---|---|---|---|---|---|---|---|---|\n");
            for (String model : modelsWithResults(role)) {
                Map<Integer, Map<String, ResultStore.Row>> runs = completeRuns(role, model, decisive);
                // 6절: 기준선과 후보 모두 3회를 채워야 판정한다. 그래도 탈락 조건에 걸린 회차는 탈락이다
                boolean complete = baseRuns.size() >= REQUIRED_RUNS && runs.size() >= REQUIRED_RUNS;
                for (var run : runs.entrySet()) {
                    Map<String, Answer> answers = new HashMap<>();
                    run.getValue().forEach((id, row) -> answers.put(id, row.answer()));
                    Scorer.RunScore s = Scorer.score(decisive, answers, baseCorrect);
                    double usd = run.getValue().values().stream()
                            .mapToDouble(row -> priceOf(model).cost(row.inputTokens(), row.outputTokens())).sum();
                    md.append(String.format(Locale.ROOT, "| %s | %d | %d/%d | %d/%d | %.1f%% | %d | %d | %d / %d | $%.3f | %s |%n",
                            model, run.getKey(), s.sameCorrect(), s.sameTotal(), s.diffCorrect(), s.diffTotal(),
                            s.balancedAccuracy() * 100, s.unsure(), s.formatFailures(), s.netLossSame(),
                            s.netLossDiff(), usd, verdict(model.equals(baseline.id()), complete, runs.size(), s)));
                }
            }
            md.append("\n회차 하나라도 탈락이면 그 모델은 탈락입니다.\n");
        }
        Files.createDirectories(out);
        Files.writeString(out.resolve("report.md"), md);
        System.out.println(md);
        return md.toString();
    }

    private static String verdict(boolean isBaseline, boolean complete, int runs, Scorer.RunScore score) {
        if (isBaseline) {
            return "기준선";
        }
        if (score.eliminated()) {
            return complete ? "탈락" : "탈락(잠정)";
        }
        return complete ? "통과" : "미완(후보 " + runs + "/" + REQUIRED_RUNS + "회 또는 기준선 부족)";
    }

    // 표에 없는 이름은 로컬 모델의 결과 파일이다
    private static Model priceOf(String model) {
        try {
            return CandidateModels.of(model);
        } catch (IllegalArgumentException e) {
            return CandidateModels.of("local:" + model);
        }
    }

    // 다 채워진 회차만, 회차 번호와 함께. 지금 프롬프트와 다른 옛 결과는 세지 않고 멈춘다
    private Map<Integer, Map<String, ResultStore.Row>> completeRuns(Role role, String model, List<Case> cases)
            throws IOException {
        Map<Integer, Map<String, ResultStore.Row>> complete = new LinkedHashMap<>();
        for (int run = 1; run <= 9; run++) {
            Map<String, ResultStore.Row> rows = store.read(role, model, run);
            if (cases.stream().allMatch(c -> rows.containsKey(c.id()))) {
                if (cases.stream().anyMatch(c -> !rows.get(c.id()).promptHash().equals(ResultStore.hash(c.prompt())))) {
                    throw new IllegalStateException("저장된 결과와 프롬프트가 다릅니다: " + role + " " + model + " " + run + "회차");
                }
                complete.put(run, rows);
            }
        }
        return complete;
    }

    private List<String> modelsWithResults(Role role) throws IOException {
        String prefix = role.name().toLowerCase() + "_";
        try (var files = Files.list(out)) {
            return files.map(p -> p.getFileName().toString())
                    .filter(n -> n.startsWith(prefix) && n.endsWith(".jsonl"))
                    .map(n -> n.substring(prefix.length(), n.lastIndexOf("_run")))
                    .distinct().sorted().toList();
        }
    }
}
