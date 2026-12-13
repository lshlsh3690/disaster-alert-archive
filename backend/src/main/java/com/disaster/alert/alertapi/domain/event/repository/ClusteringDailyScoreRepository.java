package com.disaster.alert.alertapi.domain.event.repository;

import com.disaster.alert.alertapi.domain.event.model.ClusteringDailyScore;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;

public interface ClusteringDailyScoreRepository extends JpaRepository<ClusteringDailyScore, LocalDate> {

    /** from~to(양 끝 포함) 채점 기록. 기록 없는 날은 결과에 없다 — 빈 날 채우기는 호출한 쪽이 한다. */
    List<ClusteringDailyScore> findByScoreDateBetween(LocalDate from, LocalDate to);
}
