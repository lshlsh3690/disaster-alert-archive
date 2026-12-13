package com.disaster.alert.alertapi.domain.event.controller;

import com.disaster.alert.alertapi.global.testsupport.IntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 대시보드의 권한과 구조 검사·일일 채점 응답을 실제 DB 와 함께 확인한다.
 * 테스트마다 트랜잭션이 롤백되므로 넣은 검사 행은 남지 않는다. 날짜는 실제 기록이 없을 과거(2001-03-0x)를 쓰고,
 * 조회 범위를 그 날짜로만 좁혀 로컬 DB 의 실제 기록이 섞이지 않게 한다.
 *
 * <p>인증: 이 저장소에는 컨트롤러 테스트 전례가 없어 {@link WithMockUser} 로 ROLE_ADMIN / ROLE_USER 를 흉내 낸다.
 * 권한 판정은 컨트롤러의 {@code @PreAuthorize("hasRole('ADMIN')")} 가 하므로 JWT 쿠키까지 만들 필요가 없다(JWT 필터는 쿠키가 없으면 그냥 지나간다).
 */
@IntegrationTest
@AutoConfigureMockMvc
@Transactional
class ClusteringAdminControllerTest {

    private static final String BASE = "/api/v1/admin/clustering";

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    ObjectMapper objectMapper;

    // 결정: 관리자 화면은 ADMIN 만 볼 수 있다. 일반 회원(USER)은 403 이고 ADMIN 은 200 이다. 프론트의 안내는 우회될 수 있어
    // 보안 경계가 아니므로(research R9) 백엔드가 최종으로 막아야 한다. Red 에서 ADMIN 은 뼈대도 200 이라 통과하지만,
    // USER 는 403 이 아니라 500 으로 실패한다 — @PreAuthorize 가 던진 AccessDeniedException 을 GlobalExceptionHandler 의
    // catch-all(Exception) 이 가로채 500 으로 바꾸기 때문이다(기존 /api/v1/admin/** 도 같은 문제). 고치는 일은 Green 몫이다.
    @Test
    @WithMockUser(roles = "USER")
    void 일반_회원은_403이다() throws Exception {
        // 실행·검증: 일반 회원이 구조 검사를 요청하면 거부된다
        mockMvc.perform(get(BASE + "/daily-checks?from=2001-03-01&to=2001-03-01")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void 관리자는_200이다() throws Exception {
        mockMvc.perform(get(BASE + "/daily-checks?from=2001-03-01&to=2001-03-01")).andExpect(status().isOk());
    }

    // 결정(US3): 구조 검사는 범위의 모든 날을 내고, 날짜마다 "사건 알림 수·미배정·임베딩 없음" 세 숫자를 담는다. 미배정이나
    // 임베딩 없음이 하나라도 있으면 attention 이 true — 관리자가 숫자를 일일이 읽지 않고도 문제 있는 날을 찾게 하려는 표시다.
    // Red 에서는 뼈대가 days 를 빈 목록으로 돌려줘 날짜 4개 단언에서 실패한다.
    @Test
    @WithMockUser(roles = "ADMIN")
    void 구조_검사는_날짜별_세_숫자를_내고_미배정_또는_임베딩_없음이_있으면_attention이다() throws Exception {
        // 준비: 03-04 정상(0/0), 03-03 미배정 2, 03-02 기록 없음, 03-01 임베딩 없음 1(미배정 0) — attention 의 두 조건을 각각 대표한다
        check("2001-03-04", 8, 0, 0);
        check("2001-03-03", 5, 2, 0);
        check("2001-03-01", 4, 0, 1);

        // 실행: 03-01 ~ 03-04(4일)
        JsonNode data = getData("/daily-checks?from=2001-03-01&to=2001-03-04");

        // 검증: 4일이 최신 먼저로 나온다
        JsonNode days = data.path("days");
        assertThat(days).hasSize(4);
        // 검증: 03-04 는 세 숫자가 그대로이고 문제 없음
        assertThat(days.get(0).path("recorded").asBoolean()).isTrue();
        assertThat(days.get(0).path("incidentCount").asInt()).isEqualTo(8);
        assertThat(days.get(0).path("unassignedCount").asInt()).isZero();
        assertThat(days.get(0).path("noEmbeddingCount").asInt()).isZero();
        assertThat(days.get(0).path("attention").asBoolean()).isFalse();
        // 검증: 03-03 은 미배정 2 → attention
        assertThat(days.get(1).path("unassignedCount").asInt()).isEqualTo(2);
        assertThat(days.get(1).path("attention").asBoolean()).isTrue();
        // 검증: 03-02 는 검사 기록 없음(recorded=false) — 0 건으로 지어내지 않는다
        assertThat(days.get(2).path("recorded").asBoolean()).isFalse();
        // 검증: 03-01 은 미배정 0 이지만 임베딩 없음 1 → attention
        assertThat(days.get(3).path("noEmbeddingCount").asInt()).isEqualTo(1);
        assertThat(days.get(3).path("attention").asBoolean()).isTrue();
    }

    // 결정: 일일 채점은 요청 범위의 모든 날을 최신 날짜 먼저로 내고, 기록이 없는 날은 날짜와 상태(NO_RECORD)만 낸다 — 건너뛰면
    // 채점이 안 돈 날의 구멍을 표에서 알 수 없다. 채점된 날은 건수와 판사(버전·모델)만 내고 비율·점수는 내지 않는다(판사는 참고용).
    // 판사 v2 로 채점한 옛 행(일치율 컬럼에 값이 있음)도 같은 모양으로 읽힌다.
    @Test
    @WithMockUser(roles = "ADMIN")
    void 일일_채점은_범위의_모든_날을_내고_채점된_날은_건수와_판사를_담는다() throws Exception {
        // 준비: 03-04 는 새 판사(v3) 행, 03-02 는 일치율이 남은 옛 판사(v2) 행. 03-03 은 기록 없음
        score("2001-03-04", 8, 11, 7, 2, 1, 1, 0, "v3");
        jdbc.update("UPDATE clustering_daily_score SET candidate_pair_count = 400 WHERE score_date = '2001-03-04'");
        jdbc.update("INSERT INTO clustering_daily_score(score_date, incident_count, pair_count, correctly_merged, over_merged, "
                + "missed, unsure_count, format_failure_count, judge_version, agreement_same_num, agreement_same_den, "
                + "agreement_diff_num, agreement_diff_den, prompt_tokens, completion_tokens, scored_at) "
                + "VALUES ('2001-03-02', 3, 2, 1, 0, 1, 0, 0, 'v2', 100, 110, 50, 60, 0, 0, now())");

        // 실행: 03-02 ~ 03-04(3일)
        JsonNode days = getData("/daily-scores?from=2001-03-02&to=2001-03-04").path("days");

        // 검증: 3일이 최신 먼저로 나온다
        assertThat(days).hasSize(3);
        // 검증: 03-04 는 SCORED 이고 건수와 판사 v3(gpt-4o)를 담는다
        JsonNode scored = days.get(0);
        assertThat(scored.path("date").asText()).isEqualTo("2001-03-04");
        assertThat(scored.path("status").asText()).isEqualTo("SCORED");
        assertThat(scored.path("incidentCount").asInt()).isEqualTo(8);
        assertThat(scored.path("pairCount").asInt()).isEqualTo(11);
        assertThat(scored.path("candidatePairCount").asInt()).isEqualTo(400);
        assertThat(scored.path("correctlyMerged").asInt()).isEqualTo(7);
        assertThat(scored.path("overMerged").asInt()).isEqualTo(2);
        assertThat(scored.path("missed").asInt()).isEqualTo(1);
        assertThat(scored.path("unsureCount").asInt()).isEqualTo(1);
        assertThat(scored.path("formatFailureCount").asInt()).isZero();
        assertThat(scored.path("judge").path("version").asText()).isEqualTo("v3");
        assertThat(scored.path("judge").path("model").asText()).isEqualTo("gpt-4o");
        // 검증: 기록 없는 날은 날짜와 상태 두 키뿐이다(0건으로 지어내지 않는다)
        JsonNode noRecord = days.get(1);
        assertThat(noRecord.path("status").asText()).isEqualTo("NO_RECORD");
        assertThat(noRecord.size()).isEqualTo(2);
        // 검증: 옛 v2 행도 건수와 당시 모델(gpt-4o-mini)로 읽히고, 후보 수가 없던 행이라 candidatePairCount 키가 없다
        assertThat(days.get(2).path("status").asText()).isEqualTo("SCORED");
        assertThat(days.get(2).path("missed").asInt()).isEqualTo(1);
        assertThat(days.get(2).has("candidatePairCount")).isFalse();
        assertThat(days.get(2).path("judge").path("model").asText()).isEqualTo("gpt-4o-mini");
    }

    // 결정: 한 날짜를 펼치면 그날의 과병합·과소병합 쌍만 낸다. 맞춘 쌍과 다른 날의 쌍이 섞이면 관리자가 볼 필요 없는 쌍까지 읽는다.
    // 쌍마다 두 알림의 원문·발송 시각·유형·수신 지역과 채점 당시 이벤트 번호를 담는다. 수신 지역이 없는 알림은 null 이 아니라 빈 배열이다
    // (프론트가 배열로 읽는다).
    @Test
    @WithMockUser(roles = "ADMIN")
    void 어긋난_쌍은_그날의_과병합_과소병합만_내고_두_알림의_원문과_수신_지역을_담는다() throws Exception {
        // 준비: 법정동 한 곳과 알림 셋. 9_300_000_003 은 수신 지역이 없다
        jdbc.update("INSERT INTO legal_district(code, name, is_active, is_active_string) VALUES ('9900100000', '채점테스트시', true, 'true')");
        alert(9_300_000_001L, "원문 A", "2001-03-04 09:10:00", "화재", "9900100000");
        alert(9_300_000_002L, "원문 B", "2001-03-04 11:00:00", "화재", "9900100000");
        alert(9_300_000_003L, "원문 C", "2001-03-04 12:00:00", "화재", null);
        score("2001-03-04", 3, 3, 0, 1, 1, 0, 0, "v3");
        score("2001-03-05", 1, 1, 0, 1, 0, 0, 0, "v3");
        // 준비: ① 과병합 ② 과소병합 ③ 맞춘 쌍(제외) ④ 다른 날의 과병합(제외)
        pair("2001-03-04", 9_300_000_001L, 9_300_000_002L, "DIFF", true, 9_300_000_011L, 9_300_000_011L, "OVER_MERGED");
        pair("2001-03-04", 9_300_000_001L, 9_300_000_003L, "SAME", false, 9_300_000_011L, 9_300_000_012L, "MISSED");
        pair("2001-03-04", 9_300_000_002L, 9_300_000_003L, "SAME", true, 9_300_000_011L, 9_300_000_011L, null);
        pair("2001-03-05", 9_300_000_001L, 9_300_000_002L, "DIFF", true, 9_300_000_011L, 9_300_000_011L, "OVER_MERGED");

        // 실행
        JsonNode data = getData("/daily-scores/2001-03-04/disagreements");

        // 검증: 그날 어긋난 2쌍이 저장 순서대로 나온다
        assertThat(data.path("date").asText()).isEqualTo("2001-03-04");
        JsonNode pairs = data.path("pairs");
        assertThat(pairs).hasSize(2);
        // 검증: ① 종류·판사 판정·당시 이벤트와 두 알림의 원문·발송 시각·유형·수신 지역 이름
        JsonNode over = pairs.get(0);
        assertThat(over.path("kind").asText()).isEqualTo("OVER_MERGED");
        assertThat(over.path("judgeVerdict").asText()).isEqualTo("DIFF");
        assertThat(over.path("eventA").asLong()).isEqualTo(9_300_000_011L);
        assertThat(over.path("eventB").asLong()).isEqualTo(9_300_000_011L);
        assertThat(over.path("alertA").path("id").asLong()).isEqualTo(9_300_000_001L);
        assertThat(over.path("alertA").path("sentAt").asText()).isEqualTo("2001-03-04T09:10:00");
        assertThat(over.path("alertA").path("disasterType").asText()).isEqualTo("화재");
        assertThat(over.path("alertA").path("body").asText()).isEqualTo("원문 A");
        assertThat(over.path("alertA").path("regionNames").get(0).asText()).isEqualTo("채점테스트시");
        assertThat(over.path("alertB").path("body").asText()).isEqualTo("원문 B");
        // 검증: ② 과소병합은 이벤트가 서로 다르고, 수신 지역 없는 알림은 빈 배열이다
        JsonNode missed = pairs.get(1);
        assertThat(missed.path("kind").asText()).isEqualTo("MISSED");
        assertThat(missed.path("eventA").asLong()).isNotEqualTo(missed.path("eventB").asLong());
        assertThat(missed.path("alertB").path("regionNames").isArray()).isTrue();
        assertThat(missed.path("alertB").path("regionNames")).isEmpty();
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void 어긋난_쌍이_없는_날은_빈_목록이다() throws Exception {
        JsonNode pairs = getData("/daily-scores/2001-03-01/disagreements").path("pairs");

        assertThat(pairs.isArray()).isTrue();
        assertThat(pairs).isEmpty();
    }

    /** ADMIN 으로 GET 해 200 을 확인하고, ApiResponse 의 data 부분만 JSON 으로 꺼낸다. */
    private JsonNode getData(String pathAndQuery) throws Exception {
        String body = mockMvc.perform(get(BASE + pathAndQuery))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).path("data");
    }

    private void check(String date, int incident, int unassigned, int noEmbedding) {
        jdbc.update("INSERT INTO clustering_daily_check(check_date, incident_count, unassigned_count, no_embedding_count, "
                        + "checked_at) VALUES (CAST(? AS date), ?, ?, ?, now())",
                date, incident, unassigned, noEmbedding);
    }

    /** 일일 채점 행 하나(새 판사 행 모양 - 일치율 컬럼은 비운다). */
    private void score(String date, int incident, int pairCount, int correctly, int over, int missed,
                       int unsure, int formatFailure, String version) {
        jdbc.update("INSERT INTO clustering_daily_score(score_date, incident_count, pair_count, correctly_merged, over_merged, "
                        + "missed, unsure_count, format_failure_count, judge_version, prompt_tokens, completion_tokens, scored_at) "
                        + "VALUES (CAST(? AS date), ?, ?, ?, ?, ?, ?, ?, ?, 0, 0, now())",
                date, incident, pairCount, correctly, over, missed, unsure, formatFailure, version);
    }

    /** 판정한 쌍 하나. alert_a &lt; alert_b 제약이 있어 작은 id 를 앞에 넣는다. 이벤트 id 에는 외래 키가 없다. */
    private void pair(String date, long alertA, long alertB, String verdict, boolean systemSame,
                      Long eventA, Long eventB, String disagreement) {
        jdbc.update("INSERT INTO clustering_daily_score_pair(score_date, alert_a, alert_b, judge_verdict, system_same_event, "
                        + "event_a, event_b, disagreement) VALUES (CAST(? AS date), ?, ?, ?, ?, ?, ?, ?)",
                date, alertA, alertB, verdict, systemSame, eventA, eventB, disagreement);
    }

    /** 알림 하나와 수신 지역(없으면 null). created_at 이 발송 시각이고, sn 은 외부 고유번호(UNIQUE)라 id 와 같은 큰 값을 쓴다. */
    private void alert(long id, String message, String createdAt, String type, String regionCode) {
        jdbc.update("INSERT INTO disaster_alert(disaster_alert_id, sn, message, created_at, disaster_type, alert_kind) "
                        + "VALUES (?, ?, ?, CAST(? AS timestamp), ?, 'INCIDENT')",
                id, id, message, createdAt, type);
        if (regionCode != null) {
            jdbc.update("INSERT INTO disaster_alert_region(disaster_alert_id, legal_district_code) VALUES (?, ?)", id, regionCode);
        }
    }
}
