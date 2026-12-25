package com.disaster.alert.alertapi.domain.news.model;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 출처와 무관한 검색 조건(FR-010). 출처별 문자열 조립(구글 검색 연산자 등)은 출처 구현이 한다.
 *
 * @param regions  검색에 쓸 지역 이름(예: "청도", "경북") — 하나라도 들어간 기사를 찾는다(OR)
 * @param keywords 핵심어 — 하나라도 들어간 기사를 찾는다(OR)
 * @param from     사건 첫 알림 시각
 * @param to       사건 마지막 알림 시각
 */
public record NewsSearchQuery(List<String> regions, List<String> keywords, LocalDateTime from, LocalDateTime to) {
}
