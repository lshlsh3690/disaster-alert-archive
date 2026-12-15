package com.disaster.alert.alertapi.domain.event.evaluation;

import com.disaster.alert.alertapi.domain.event.evaluation.AssignmentReader.PairFacts;
import com.disaster.alert.alertapi.domain.event.evaluation.LabelJson.LabeledPair;
import com.disaster.alert.alertapi.domain.event.evaluation.PairCounter.Observation;
import com.disaster.alert.alertapi.domain.event.evaluation.ReportFormatter.Row;
import com.disaster.alert.alertapi.domain.event.repository.EvaluationLabelRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 클러스터링 평가 실행 진입점. 사용법은 specs/006-clustering-evaluation/quickstart.md "실행" 절.
 *
 * <p>라벨은 접속한 DB 에서만 읽어 이벤트 배정과 비교한다.
 * {@code --eval.dataset=<셋 이름>}(필수)은 관리자 화면에서 관리하는 평가 셋 라벨(evaluation_pair_label)을 정답으로 쓴다.
 * {@code --eval.report}(선택) 경로에 마크다운 리포트를 쓴다.
 */
@Slf4j
@Component
@Profile("eval")
@RequiredArgsConstructor
public class EvaluationRunTool implements ApplicationRunner {

    private final AssignmentReader assignmentReader;
    private final EvaluationLabelRepository evaluationLabelRepository;
    private final ConfigurableApplicationContext context;

    /** 평가에 쓸 라벨 쌍과 리포트 머리에 적을 데이터셋 이름. */
    private record LabelSource(String datasetName, List<LabeledPair> pairs) {
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        // 실행은 모두 backend/ 에서, eval 프로필로 평가 사본 DB 에 붙어 한다. 아래 예시의 사본은 disaster_alert_eval_v6.
        // 1) 라벨을 먼저 끝까지 읽는다 - 라벨이 없으면 채점(DB 배정 조회)을 시작하기 전에 실패한다.
        //    평가 셋 라벨(evaluation_pair_label)을 --eval.dataset 의 셋 이름으로 고른다
        //    → pairs   : [LabeledPair(25154, 28106, SAME), LabeledPair(24037, 28111, DIFF), ...]
        //    예) 평가 셋 라벨로 채점:
        //    ./gradlew bootRun --args='--spring.profiles.active=eval --spring.datasource.url=jdbc:postgresql://localhost:5432/disaster_alert_eval_v6 --eval.dataset=cluster-eval-2026-11 --eval.report=evaluation/reports/<새 리포트 이름>.md'
        LabelSource source = readDatasetFromDb(args);
        String dataset = source.datasetName();
        List<LabeledPair> pairs = source.pairs();
        //    저장 경로도 여기서 확인한다 - 옵션이 잘못됐는데 채점이 다 끝난 뒤에야 실패하지 않도록
        Path reportPath = args.containsOption("eval.report")
                ? Path.of(singleValue(args, "eval.report", "--eval.report=<리포트 경로> 값이 비어 있습니다")) : null;
        // 2) 쌍마다 두 알림의 이벤트 배정을 DB 에서 읽어 관측으로 만들고 센다
        //    pairs → 관측: [Observation(25154, 28106, SAME, assigned=true, sameEvent=false), ...]
        //    관측 → result: PairCountResult(correctlyMerged=2, missed=2, overMerged=1, correctlySeparated=1, excludedUnsure=0,
        //                  excludedUnassigned=0, underMergeRate=50.0, overMergeRate=33.3, wrongPairs=[(25154,28106,MISSED), ...])
        PairCountResult result = PairCounter.count(pairs.stream().map(this::observe).toList());

        // 3) 틀린 쌍(과소병합·과병합)에만 사실 4개를 붙인다
        //    WrongPair(25154, 28106, MISSED) → Row(25154, 28106, PairFacts("산불", "산불", true, 5, 0.2))
        List<Row> rows = result.wrongPairs().stream().map(w -> {
            PairFacts facts = assignmentReader.findFacts(w.alertA(), w.alertB());
            return new Row(w.alertA(), w.alertB(), w.kind(), facts);
        }).toList();

        // 4) 리포트는 균형 정확도·두 비율·보조 비율·판단 없는 기준선 순이며(기준선은 포매터가 개수에서 구한다),
        //    항상 로그로 쓰고 경로가 있으면 파일로도 쓴다.
        String report = ReportFormatter.format(dataset, LocalDateTime.now(), result, rows);
        writeReport(report, reportPath);

        // 5) 끝나면 종료한다. System.exit 로 넘겨야 프로세스 종료 코드가 결과와 같아진다(안 넘기면 정상 실행도 1 로 끝났다)
        System.exit(SpringApplication.exit(context, () -> 0));
    }

    // 리포트는 항상 로그로, 경로가 있으면 파일로도 쓴다
    private static void writeReport(String report, Path reportPath) throws IOException {
        log.info("\n{}", report);
        if (reportPath != null) {
            Files.writeString(reportPath, report, StandardCharsets.UTF_8);
        }
    }

    // 두 알림 모두 이벤트에 있을 때만 assigned, 그때만 같은 이벤트 여부를 비교한다
    // 예) 25154 → 이벤트 7, 28106 → 이벤트 9 : assigned=true, sameEvent=false
    //     25154 → 이벤트 7, 28106 → 배정 없음 : assigned=false (비율에서 제외, 미배정 건수로만 센다)
    private Observation observe(LabeledPair p) {
        Optional<Long> eventA = assignmentReader.findEventId(p.alertA());
        Optional<Long> eventB = assignmentReader.findEventId(p.alertB());
        boolean assigned = eventA.isPresent() && eventB.isPresent();
        return new Observation(p.alertA(), p.alertB(), p.label(), assigned, assigned && eventA.equals(eventB));
    }

    // 같은 옵션을 두 번 주면 뒤쪽 값을 조용히 버리지 않고 실패한다 - 사용자가 믿는 입력과 실제 채점 입력이 달라지면 안 된다
    private static String singleValue(ApplicationArguments args, String name, String emptyMessage) {
        List<String> values = args.getOptionValues(name);
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException(emptyMessage);
        }
        if (values.size() > 1) {
            throw new IllegalArgumentException("--" + name + " 는 한 번만 줄 수 있습니다(받은 값 " + values.size() + "개: "
                    + String.join(", ", values) + ")");
        }
        return values.get(0);
    }

    // 관리자 화면에서 관리하는 평가 셋 라벨(evaluation_pair_label)을 셋 이름으로 읽는다. 넣은 순서(id)라 리포트의 쌍 순서가 매번 같다.
    // 평가는 로컬 사본에서 돌므로, 운영에서 라벨을 고쳤다면 그 라벨을 사본에 먼저 넣어야 한다(backend/evaluation/README.md).
    private LabelSource readDatasetFromDb(ApplicationArguments args) {
        String dataset = singleValue(args, "eval.dataset", "--eval.dataset=<평가 셋 이름, 예: cluster-eval-2026-11> 값이 비어 있습니다");
        List<LabeledPair> pairs = evaluationLabelRepository.findByDatasetOrderByIdAsc(dataset).stream()
                .map(l -> new LabeledPair(l.getAlertAId(), l.getAlertBId(), l.getLabel()))
                .toList();
        if (pairs.isEmpty()) {
            throw new IllegalArgumentException("평가 셋 '" + dataset + "' 의 라벨이 이 DB 의 evaluation_pair_label 테이블에 없습니다 — "
                    + "backend/evaluation/datasets/pair_label_data_*.sql 을 먼저 넣었는지 확인하세요");
        }
        return new LabelSource(dataset + " (DB, " + pairs.size() + "쌍)", pairs);
    }
}
