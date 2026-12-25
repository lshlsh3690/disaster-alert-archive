package com.disaster.alert.alertapi.domain.news.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 기사를 "다시 찾을지" 판정하는 규칙 중 US1 범위(기록 없음, 종료된 성공 사건)만 고정한다.
 * 진행 중 6시간 갱신·실패 재시도는 이후 Red 에서 추가한다.
 *
 * <p>요청마다 구글을 부르면 크롤러 폭주에 막히므로, 끝난 사건은 한 번 찾은 결과를 계속 쓰고 처음 열 때만 찾는다.
 * Red 단계 뼈대는 항상 false 를 돌려준다 — 그래서 "기록 없음" 테스트만 단언에서 실패하고,
 * "종료된 성공 사건" 테스트는 정답이 false 라 뼈대가 우연히 통과한다.
 */
class NewsRefreshPolicyTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 19, 12, 0);

    @Test
    @DisplayName("검색 기록이 없으면 찾는다")
    void searchesWhenNoRecord() {
        // 준비: 한 번도 검색한 적 없는 사건 — 상태·시각이 null
        NewsRefreshPolicy policy = new NewsRefreshPolicy(6);

        // 실행 + 검증: 종료된 사건이어도 기록이 없으면 처음 한 번은 찾는다
        assertThat(policy.shouldSearch(null, null, false, NOW)).isTrue();
    }

    @Test
    @DisplayName("종료된 사건이고 마지막 검색이 성공이면 찾지 않는다")
    void doesNotSearchFinishedEventAfterSuccess() {
        // 준비: 한 달 전에 FOUND 로 끝난 종료 사건 — 더 이상 새 기사가 거의 나오지 않는다
        NewsRefreshPolicy policy = new NewsRefreshPolicy(6);
        LocalDateTime searchedAt = NOW.minusDays(30);

        // 실행 + 검증: 시간이 한참 지나도 종료 사건은 저장된 목록을 그대로 쓴다
        assertThat(policy.shouldSearch(NewsSearchStatus.FOUND, searchedAt, false, NOW)).isFalse();
    }

    @Test
    @DisplayName("0건이었던 기록은 종료된 사건이라도 주기가 지나면 다시 찾는다 — 기사를 나중에 받을 수 있다")
    void searchesAgainAfterEmptyResult() {
        NewsRefreshPolicy policy = new NewsRefreshPolicy(6);

        assertThat(policy.shouldSearch(NewsSearchStatus.NONE, NOW.minusHours(7), false, NOW)).isTrue();
        assertThat(policy.shouldSearch(NewsSearchStatus.NONE, NOW.minusHours(5), false, NOW)).isFalse();
    }
}
