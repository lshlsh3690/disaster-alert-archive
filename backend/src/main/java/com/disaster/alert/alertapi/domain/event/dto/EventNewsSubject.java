package com.disaster.alert.alertapi.domain.event.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 사건 관련 기사 찾기에 필요한 사건 정보(specs/010-news-event-link). 기사 맥락(domain/news)이 사건 맥락의
 * 리포지토리를 직접 읽지 않도록 사건 맥락 service 가 만들어 넘긴다(헌법 VII). 번역은 하지 않는다.
 *
 * @param primaryDisasterType 대표 재난 유형(검색 핵심어의 기준. "기타"면 LLM 핵심어)
 * @param primaryRegionName   대표 지역명(예: "경상북도 청도군")
 * @param firstAlertAt        첫 알림 시각
 * @param lastAlertAt         마지막 알림 시각
 * @param active              진행 중 여부 — 사건 상세 응답과 같은 계산({@code DisasterEvent.isActive})
 * @param messages            서로 다른 문자 본문, 발령순(실종자 판정·핵심어 추출 입력)
 * @param regionNamesByAlert  알림마다의 지역명, 발령순(번진 지역까지 기사를 찾기 위한 입력)
 */
public record EventNewsSubject(
        String primaryDisasterType,
        String primaryRegionName,
        LocalDateTime firstAlertAt,
        LocalDateTime lastAlertAt,
        boolean active,
        List<String> messages,
        List<List<String>> regionNamesByAlert
) {
}
