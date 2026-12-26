package com.disaster.alert.alertapi.domain.event.service;

import com.disaster.alert.alertapi.domain.event.evaluation.AlertSnapshot;
import com.disaster.alert.alertapi.domain.event.evaluation.AssignmentReader;
import com.disaster.alert.alertapi.domain.event.evaluation.JudgeInputAssembler;
import com.disaster.alert.alertapi.domain.event.evaluation.JudgeInputAssembler.Session;
import com.disaster.alert.alertapi.domain.event.judge.ClusteringJudge;
import com.disaster.alert.alertapi.domain.event.judge.ClusteringJudge.JudgeResult;
import com.disaster.alert.alertapi.domain.event.judge.DailyScoreCounter;
import com.disaster.alert.alertapi.domain.event.judge.DailyScoreCounter.DayCounts;
import com.disaster.alert.alertapi.domain.event.judge.DailyScoreCounter.JudgedPair;
import com.disaster.alert.alertapi.domain.event.judge.PairSampler;
import com.disaster.alert.alertapi.domain.event.model.ClusteringDailyScore;
import com.disaster.alert.alertapi.domain.event.model.ClusteringDailyScorePair;
import com.disaster.alert.alertapi.domain.event.repository.ClusteringDailyScorePairRepository;
import com.disaster.alert.alertapi.domain.event.repository.ClusteringDailyScoreRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 하루치 사건 알림 쌍을 판사(LLM)에게 물어 과병합·과소병합 건수를 {@code clustering_daily_score}·{@code clustering_daily_score_pair} 에 남긴다.
 *
 * <p>판사 판정은 정답이 아니라 참고용이다. 그래서 건수만 남기고 비율·점수는 만들지 않는다. 쌍마다 판정을 함께 남겨
 * 관리자가 어긋난 쌍의 원문을 직접 읽고 판단하게 한다.
 *
 * <p>스케줄러({@code ClusteringDailyScoreScheduler})가 기록 없는 날마다 {@link #score} 를 부른다. <b>유료 호출</b>이다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ClusteringDailyScoreService {

    // 판정 쌍의 간격 상한(시간). 평가 셋을 뽑은 틀(168시간)과 같다
    private static final int WINDOW_HOURS = 168;
    // 하루 판정 쌍 상한. 후보 쌍은 알림 수의 제곱으로 늘어 큰 사건 날 비용이 튄다(2025-03-25 경북 산불 12,122쌍 ≈ $46,
    // 당시 gpt-4o 쌍당 ≈ $0.0038, 지금 gpt-5.6-luna 쌍당 ≈ $0.0003). 상한이면 하루 최대 ≈ $0.09 이다
    private static final int MAX_PAIRS_PER_DAY = 300;
    // 판정이 오래 걸리는 하루치라 멈춘 건지 알 수 있게 이 간격마다 진행을 남긴다
    private static final int PROGRESS_INTERVAL = 100;

    private static final String COUNT_INCIDENTS = """
            SELECT COUNT(*) FROM disaster_alert
            WHERE created_at >= ? AND created_at < ? AND alert_kind = 'INCIDENT'
            """;

    // 판정 대상 쌍. x = 그날 사건 알림, y = x 보다 앞선 168시간 안의 사건 알림(x 와 같은 날 알림 포함).
    //  ① 시스템이 같은 이벤트에 넣은 쌍: 유형·지역 조건 없음 - 클러스터링 후보 검색이 유형을 보지 않아 유형이 다른 알림도
    //     한 이벤트에 들어갈 수 있고, 그 과병합을 놓치지 않으려는 것이다
    //  ② 다른 이벤트에 있는 쌍: 같은 유형이고 수신 시군구를 공유하거나 region_adjacency 이웃인 경우만(두 알림 모두 이벤트에 배정돼 있어야 함)
    // region 은 수신 시군구(법정동 코드 앞 5자리)이고, 시도 전체 선택(xx000)은 어느 시군구도 뜻하지 않아 뺀다.
    // (y.created_at, y.id) < (x.created_at, x.id) 는 같은 시각이어도 한 방향만 잡는 순서다. 결과는 (작은 id, 큰 id)로
    // 정규화하고 DISTINCT 로 겹침을 없애 같은 쌍을 두 번 판정(유료)하지 않는다. event_a/event_b 는 정규화된 순서를 따른다.
    private static final String PAIRS_SQL = """
            WITH x AS (
                SELECT disaster_alert_id AS id, created_at, disaster_type, event_id
                FROM disaster_alert
                WHERE created_at >= ? AND created_at < ? AND alert_kind = 'INCIDENT'
            ),
            y AS (
                SELECT disaster_alert_id AS id, created_at, disaster_type, event_id
                FROM disaster_alert
                WHERE created_at >= ? AND created_at < ? AND alert_kind = 'INCIDENT'
            ),
            region AS (
                SELECT DISTINCT r.disaster_alert_id AS id, LEFT(r.legal_district_code, 5) AS sgg
                FROM disaster_alert_region r
                JOIN y ON y.id = r.disaster_alert_id
                WHERE SUBSTRING(r.legal_district_code FROM 3 FOR 3) <> '000'
            )
            SELECT DISTINCT
                LEAST(x.id, y.id) AS alert_a,
                GREATEST(x.id, y.id) AS alert_b,
                CASE WHEN x.id < y.id THEN x.event_id ELSE y.event_id END AS event_a,
                CASE WHEN x.id < y.id THEN y.event_id ELSE x.event_id END AS event_b
            FROM x
            JOIN y ON (y.created_at, y.id) < (x.created_at, x.id)
                  AND y.created_at >= x.created_at - make_interval(hours => ?)
            WHERE (x.event_id IS NOT NULL AND x.event_id = y.event_id)
               OR (x.event_id IS NOT NULL AND y.event_id IS NOT NULL AND x.event_id <> y.event_id
                   AND y.disaster_type = x.disaster_type
                   AND (EXISTS (SELECT 1 FROM region rx JOIN region ry ON ry.sgg = rx.sgg
                                WHERE rx.id = x.id AND ry.id = y.id)
                        OR EXISTS (SELECT 1 FROM region rx
                                   JOIN region_adjacency a ON a.region_code = rx.sgg
                                   JOIN region ry ON ry.sgg = a.neighbor_code
                                   WHERE rx.id = x.id AND ry.id = y.id)))
            ORDER BY alert_a, alert_b
            """;

    /**
     * 판정 대상 쌍 하나. 이벤트 id 는 채점 시점의 배정이며 alertA < alertB 순서를 따른다.
     * <p>예: (101, 205, 이벤트 7, 이벤트 7) → 시스템이 같은 이벤트로 묶은 쌍
     */
    private record TargetPair(long alertA, long alertB, Long eventA, Long eventB) {
        boolean systemSameEvent() {
            return eventA != null && eventA.equals(eventB);
        }
    }

    /**
     * 대상 쌍과 판사 결과(판정·토큰).
     * <p>예: (101↔205 쌍, SAME·입력 1,500토큰) → 건수 계산과 저장에 같이 넘어간다
     */
    private record JudgedTarget(TargetPair target, JudgeResult result) {
        JudgedPair toJudgedPair() {
            return new JudgedPair(target.alertA(), target.alertB(), target.systemSameEvent(), result.verdict());
        }
    }

    private final JdbcTemplate jdbcTemplate;
    private final AssignmentReader assignmentReader;
    private final JudgeInputAssembler inputAssembler;
    private final ClusteringJudge judge;
    private final ClusteringDailyScoreRepository scoreRepository;
    private final ClusteringDailyScorePairRepository pairRepository;
    private final TransactionTemplate transactionTemplate;

    /**
     * 그날(created_at 이 그날 00:00 이상, 다음날 00:00 미만) 발송된 사건 알림 쌍을 판사에게 물어 건수를 저장한다.
     * <p>예: 판정 11쌍 중 시스템 묶음 + 판사 DIFF 2쌍, 시스템 분리 + 판사 SAME 1쌍 → 과병합 2, 과소병합 1
     *
     * <p>후보 쌍이 하루 상한({@value #MAX_PAIRS_PER_DAY})을 넘으면 날짜 시드 표본만 판정하고, 후보 수는 따로 저장한다.
     *
     * <p>날짜는 시간대 변환 없이 {@code created_at} 컬럼 값과 바로 견준다 - 이 컬럼은 KST 벽시계 시각으로 저장되고
     * 일일 구조 검사({@code ClusteringDailyCheckService})도 같은 방식으로 날짜를 자른다.
     *
     * <p>판사 호출이 하나라도 예외를 내면 예외를 그대로 올리고 <b>아무것도 저장하지 않는다</b> - 일부만 저장하면 그날 건수가
     * 틀린 값으로 남고, 기록이 없어야 다음 실행이 그날을 다시 채점한다. 이미 쓴 호출 비용은 버려진다.
     *
     * @param date 채점할 날
     */
    public void score(LocalDate date) {
        // 1) 대상 쌍을 모은다. 여기까지는 DB 읽기뿐이라 쌍이 0개여도 "채점함" 행을 남길 수 있다
        LocalDateTime from = date.atStartOfDay();
        LocalDateTime to = date.plusDays(1).atStartOfDay();
        int incidentCount = jdbcTemplate.queryForObject(COUNT_INCIDENTS, Integer.class, from, to);
        List<TargetPair> candidates = findTargetPairs(from, to);
        List<TargetPair> targets = sampleTargets(date, candidates);

        // 2) 판사를 쌍마다 부른다. 이 구간은 DB 트랜잭션 밖이다 - LLM 호출이 길어 커넥션을 잡고 있으면 안 된다
        List<JudgedTarget> judged = judgeAll(date, targets);

        // 3) 건수를 세고, 다 끝난 뒤에야 한 트랜잭션으로 저장한다
        DayCounts counts = DailyScoreCounter.count(judged.stream().map(JudgedTarget::toJudgedPair).toList());
        ClusteringDailyScore day = ClusteringDailyScore.of(date, incidentCount, candidates.size(), counts,
                ClusteringJudge.PROMPT_VERSION,
                judged.stream().mapToLong(j -> j.result().promptTokens()).sum(),
                judged.stream().mapToLong(j -> j.result().completionTokens()).sum(), LocalDateTime.now());
        List<ClusteringDailyScorePair> pairRows = judged.stream().map(j -> toRow(date, j)).toList();
        transactionTemplate.executeWithoutResult(status -> {
            // 쌍 행이 일 행을 외래 키로 참조하므로 일 행을 먼저 밀어 넣는다(IDENTITY 쌍은 저장 즉시 INSERT)
            scoreRepository.saveAndFlush(day);
            pairRepository.saveAll(pairRows);
        });
        log.info("클러스터링 일일 채점 {}: 판사 {}({}) 후보 {}쌍 중 판정 {}쌍 - 맞게 묶음 {}, 과병합 {}, 과소병합 {}, UNSURE {}, 형식 실패 {}",
                date, ClusteringJudge.PROMPT_VERSION, ClusteringJudge.MODEL, candidates.size(), counts.pairCount(),
                counts.correctlyMerged(), counts.overMerged(), counts.missed(), counts.unsureCount(),
                counts.formatFailureCount());
    }

    // 그날 사건 알림과 앞선 168시간 안의 사건 알림으로 판사에게 물을 후보 쌍을 DB에서 찾아 돌려주는 함수
    // 입력 데이터 -> 출력 데이터: 2026-12-12 00:00 ~ 2026-12-13 00:00 -> [(알림 101, 알림 205, 이벤트 7, 이벤트 7), (알림 102, 알림 310, 이벤트 8, 이벤트 9), …]
    // 부가 데이터 변화: 없음 (읽기만 함, 시스템이 같은 이벤트에 넣은 쌍과 같은 유형·같거나 인접한 시군구의 다른 이벤트 쌍만 담김)
    private List<TargetPair> findTargetPairs(LocalDateTime from, LocalDateTime to) {
        // y 의 하한은 그날 시작 - 168시간: 그날 첫 알림의 168시간 전까지 볼 수 있게 한다
        return jdbcTemplate.query(PAIRS_SQL, (rs, i) -> new TargetPair(rs.getLong("alert_a"), rs.getLong("alert_b"),
                        nullableLong(rs.getLong("event_a"), rs.wasNull()), nullableLong(rs.getLong("event_b"), rs.wasNull())),
                from, to, from.minusHours(WINDOW_HOURS), to, WINDOW_HOURS);
    }

    /**
     * 후보가 하루 상한을 넘으면 날짜를 시드로 한 무작위 표본만 남긴다. 같은 날은 언제 다시 채점해도 같은 쌍이다.
     * 후보는 {@code PAIRS_SQL} 이 (alert_a, alert_b) 순으로 정렬해 오고 표본은 그 순서를 지켜, 판정 순서도 고정된다.
     * <p>예: 2025-03-25 후보 12,122쌍 → 그날 시드로 고른 300쌍(alertA·alertB 오름차순), 후보 17쌍인 날 → 17쌍 그대로
     */
    private static List<TargetPair> sampleTargets(LocalDate date, List<TargetPair> candidates) {
        List<TargetPair> targets = PairSampler.sample(candidates, MAX_PAIRS_PER_DAY, date.toEpochDay());
        if (targets.size() < candidates.size()) {
            log.warn("클러스터링 일일 채점 {}: 후보 {}쌍이 하루 상한을 넘어 날짜 시드 표본 {}쌍만 판정한다",
                    date, candidates.size(), targets.size());
        }
        return targets;
    }

    private static Long nullableLong(long value, boolean wasNull) {
        return wasNull ? null : value;
    }

    /**
     * 쌍을 순차로 판정한다(동시 호출 이득이 작고 요금 한도 문제를 만들지 않으려는 선택). 실패하면 어느 쌍인지 남기고 예외를 올려 그날 채점을 중단한다.
     * <p>예: 12쌍 중 5번째에서 호출 실패 → "date=2026-12-12 쌍 101 ↔ 205 (4/12쌍 판정 뒤)" 예외, 저장 없음
     */
    private List<JudgedTarget> judgeAll(LocalDate date, List<TargetPair> targets) {
        List<JudgedTarget> judged = new ArrayList<>();
        if (targets.isEmpty()) {
            return judged;
        }
        // 판정 전에 그날 쌍 수를 남긴다 - 도중에 실패해도 그날이 몇 쌍짜리(얼마짜리)였는지 로그로 알 수 있게
        log.info("클러스터링 일일 채점 시작: {} 판정 대상 {}쌍", date, targets.size());
        Session inputs = inputAssembler.open();
        Map<Long, AlertSnapshot> snapshots = new HashMap<>();
        for (int i = 0; i < targets.size(); i++) {
            TargetPair pair = targets.get(i);
            AlertSnapshot first = snapshots.computeIfAbsent(pair.alertA(), assignmentReader::findAlert);
            AlertSnapshot second = snapshots.computeIfAbsent(pair.alertB(), assignmentReader::findAlert);
            JudgeResult result;
            try {
                result = judge.judge(inputs.toInput(first, second));
            } catch (RuntimeException e) {
                throw new IllegalStateException("클러스터링 일일 채점 중단: 판사 호출 실패 date=" + date + " 쌍 "
                        + pair.alertA() + " ↔ " + pair.alertB() + " (" + i + "/" + targets.size() + "쌍 판정 뒤)", e);
            }
            judged.add(new JudgedTarget(pair, result));
            if ((i + 1) % PROGRESS_INTERVAL == 0) {
                log.info("클러스터링 일일 채점 진행: {} {}/{}쌍", date, i + 1, targets.size());
            }
        }
        return judged;
    }

    /**
     * 판정한 쌍을 저장할 한 줄로 만든다. 어긋난 방향은 순수 규칙(DailyScoreCounter)이 정한다.
     * <p>예: 시스템 같은 이벤트 + 판사 DIFF → 과병합 쌍, 시스템 다른 이벤트 + 판사 SAME → 과소병합 쌍, 일치 → 어긋남 없음(null)
     */
    private static ClusteringDailyScorePair toRow(LocalDate date, JudgedTarget j) {
        TargetPair p = j.target();
        return ClusteringDailyScorePair.of(date, p.alertA(), p.alertB(), j.result().verdict(), p.systemSameEvent(),
                p.eventA(), p.eventB(),
                DailyScoreCounter.disagreementOf(p.systemSameEvent(), j.result().verdict()).orElse(null));
    }
}
