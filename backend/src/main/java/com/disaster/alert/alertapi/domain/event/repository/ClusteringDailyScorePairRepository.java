package com.disaster.alert.alertapi.domain.event.repository;

import com.disaster.alert.alertapi.domain.event.model.ClusteringDailyScorePair;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface ClusteringDailyScorePairRepository extends JpaRepository<ClusteringDailyScorePair, Long> {

    /** 그날 판정한 쌍 전부. */
    List<ClusteringDailyScorePair> findByScoreDate(LocalDate scoreDate);

    /** 그날 어긋난 쌍(과병합·과소병합)만, 저장 순서대로. 맞춘 쌍과 UNSURE·형식 실패는 disagreement 가 null 이라 빠진다. */
    List<ClusteringDailyScorePair> findByScoreDateAndDisagreementIsNotNullOrderByIdAsc(LocalDate scoreDate);
}
