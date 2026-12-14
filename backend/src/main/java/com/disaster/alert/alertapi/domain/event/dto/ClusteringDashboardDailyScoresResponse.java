package com.disaster.alert.alertapi.domain.event.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.LocalDate;
import java.util.List;

/**
 * 관리자 대시보드 "일일 채점" 응답. 요청 범위의 모든 날이 최신 날짜 먼저로 들어간다.
 * 건수는 판사(LLM) 판정 기준이라 정답이 아니라 참고용이다.
 */
public record ClusteringDashboardDailyScoresResponse(LocalDate from, LocalDate to, List<Day> days) {

    /** 날짜 칸 상태. SCORED = 채점 기록 있음(판정 0쌍인 날 포함), NO_RECORD = 그날 기록 없음. */
    public enum Status {
        SCORED, NO_RECORD
    }

    /**
     * 날짜 하나. 기록이 없는 날(NO_RECORD)은 날짜와 상태만 채우고 나머지는 null 이라 JSON 에서 빠진다.
     * pairCount 는 UNSURE·형식 실패를 포함한 판정 쌍 수, candidatePairCount 는 하루 상한으로 표본을 뽑기 전의 후보 쌍 수다
     * (상한 이하인 날은 pairCount 와 같고, 이 값을 남기기 전의 옛 기록은 null).
     * <p>예: 후보 12,122쌍 중 300쌍 판정한 날 → pairCount 300, candidatePairCount 12122
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Day(LocalDate date, Status status,
                      Integer incidentCount, Integer pairCount, Integer candidatePairCount,
                      Integer correctlyMerged, Integer overMerged, Integer missed,
                      Integer unsureCount, Integer formatFailureCount,
                      Judge judge) {

        /**
         * 기록이 없는 날. 날짜와 상태만 채우고 나머지는 null 이다.
         * <p>예: 2026-12-09 → Day(2026-12-09, NO_RECORD, null …), JSON 은 date·status 만
         */
        public static Day noRecord(LocalDate date) {
            return new Day(date, Status.NO_RECORD, null, null, null, null, null, null, null, null, null);
        }
    }

    /**
     * 그날 채점에 쓴 판사. model 은 모르는 버전이면 null 이다.
     * <p>예: version v3 → model gpt-4o, version v9 → model null
     */
    public record Judge(String version, String model) {
    }
}
