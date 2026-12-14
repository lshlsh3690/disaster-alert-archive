package com.disaster.alert.alertapi.domain.event.dto;

import com.disaster.alert.alertapi.domain.event.judge.DailyScoreCounter.Disagreement;
import com.disaster.alert.alertapi.domain.event.judge.JudgeVerdict;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 관리자 대시보드 "일일 채점" 표에서 한 날짜를 펼쳤을 때 보이는 그날의 어긋난 쌍(과병합·과소병합). 어긋난 쌍이 없으면 빈 목록이다.
 */
public record ClusteringDashboardDisagreementsResponse(LocalDate date, List<Pair> pairs) {

    /**
     * 어긋난 쌍 하나. eventA·eventB 는 채점 당시 시스템이 두 알림을 넣은 이벤트 id 다(과병합이면 둘이 같다).
     * <p>예: 이벤트 7 안의 두 알림을 판사가 DIFF 로 답함 → kind 과병합, eventA 7, eventB 7
     */
    public record Pair(Disagreement kind, JudgeVerdict judgeVerdict, Long eventA, Long eventB,
                       Alert alertA, Alert alertB) {
    }

    /**
     * 알림 하나. regionNames 는 수신 지역 이름이다. 채점 뒤 지역 백필이 있으면 판사가 본 목록과 다를 수 있어 지금 DB 값을 보여 준다.
     * <p>예: 충청북도 청주시 상당구 알림 → regionNames ["충청북도 청주시 상당구"]
     */
    public record Alert(long id, LocalDateTime sentAt, String disasterType, List<String> regionNames, String body) {
    }
}
