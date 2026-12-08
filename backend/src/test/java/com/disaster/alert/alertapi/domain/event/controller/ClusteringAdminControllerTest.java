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
 * 관리자 대시보드의 권한과 구조 검사 응답을 실제 DB 와 함께 확인한다.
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
}
