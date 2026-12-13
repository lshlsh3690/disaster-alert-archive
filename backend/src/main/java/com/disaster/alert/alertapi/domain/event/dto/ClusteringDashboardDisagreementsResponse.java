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
     */
    public record Pair(Disagreement kind, JudgeVerdict judgeVerdict, Long eventA, Long eventB,
                       Alert alertA, Alert alertB) {
    }

    /** 알림 하나. regionNames 는 판사가 본 수신 지역 이름이다. */
    public record Alert(long id, LocalDateTime sentAt, String disasterType, List<String> regionNames, String body) {
    }
}
