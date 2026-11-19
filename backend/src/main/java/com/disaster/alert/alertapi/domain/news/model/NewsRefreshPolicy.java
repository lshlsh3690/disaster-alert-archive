package com.disaster.alert.alertapi.domain.news.model;

import java.time.LocalDateTime;

/**
 * 저장된 검색 기록·사건 진행 여부·현재 시각으로 기사를 다시 찾을지 판정한다(FR-008, research R3 표).
 *
 * <p>요청마다 출처를 부르면 크롤러 폭주에 막히므로, 끝난 사건은 한 번 찾은 결과를 계속 쓰고
 * 진행 중 사건만 주기적으로 갱신한다. 실패한 검색은 진행 여부와 무관하게 주기 뒤 한 번 더 시도한다.
 */
public class NewsRefreshPolicy {

    private final int refreshHours;

    public NewsRefreshPolicy(int refreshHours) {
        this.refreshHours = refreshHours;
    }

    /**
     * @param lastStatus     마지막 검색 상태. 기록이 없으면 null
     * @param lastSearchedAt 마지막 검색 시각. 기록이 없으면 null
     * @param active         사건 진행 여부(사건 상세와 같은 계산)
     */
    public boolean shouldSearch(NewsSearchStatus lastStatus, LocalDateTime lastSearchedAt,
                                boolean active, LocalDateTime now) {
        // 1) 기록이 없으면 처음 여는 것이므로 찾는다
        if (lastStatus == null) {
            return true;
        }
        // 2) 실패한 기록은 진행 여부와 무관하게 주기가 지나야 다시 시도한다 — 안 그러면 요청마다 출처를 부른다
        boolean intervalPassed = !now.isBefore(lastSearchedAt.plusHours(refreshHours));
        if (lastStatus == NewsSearchStatus.FAILED) {
            return intervalPassed;
        }
        // 3) 성공(FOUND/NONE)한 기록은 진행 중 사건만 주기마다 갱신하고, 종료된 사건은 다시 찾지 않는다
        return active && intervalPassed;
    }
}
