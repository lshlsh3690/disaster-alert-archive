package com.disaster.alert.alertapi.domain.news.model;

/**
 * 사건 기사 검색 기록의 상태(data-model.md 상태 전이).
 *
 * <ul>
 *   <li>{@link #FOUND} — 보여줄 기사가 1건 이상 저장돼 있다</li>
 *   <li>{@link #NONE} — 찾았으나 남은 기사가 없다(또는 기타 유형인데 검색 핵심어가 없다)</li>
 *   <li>{@link #FAILED} — 출처 실패·거부, 핵심어 추출 실패. 저장된 기사가 있으면 이 상태가 되지 않는다(FOUND 유지)</li>
 * </ul>
 */
public enum NewsSearchStatus {
    FOUND,
    NONE,
    FAILED
}
