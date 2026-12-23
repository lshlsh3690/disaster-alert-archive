package com.disaster.alert.alertapi.domain.disasteralert.repository;

import com.disaster.alert.alertapi.domain.disasteralert.dto.AlertSummaryDto;
import com.disaster.alert.alertapi.domain.disasteralert.dto.LatestAlertResponse;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.domain.disasteralert.model.AlertKind;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DisasterAlertRepository extends JpaRepository<DisasterAlert, Long>, DisasterAlertRepositoryCustom {
    boolean existsBySn(Long sn);

    /**
     * 원 출처 고유번호(sn, 유일)로 알림 한 건 + 그 알림이 속한 사건의 대표 알림 sn. 기록관 영구 링크 해석용.
     *
     * <p><b>한 문장으로 읽는 이유</b>: 알림 조회와 대표 sn 조회를 두 번에 나누면, 백필이 그 사이에 사건을 지우고
     * 다시 만들 때 "옛 사건 ID + 새 사건의 대표 sn" 처럼 서로 다른 시점의 값이 섞인다. 한 SELECT 는 한 스냅샷을 본다.
     *
     * <p>대표 알림 = 같은 사건 알림 중 {@code created_at} 오름차순, 같으면 {@code sn} 오름차순 첫 알림
     * ({@code DisasterEventRepository#findRepresentativeSn} 과 같은 규칙). 사건에 안 묶였으면 null.
     *
     * @return 0행 또는 1행. 열 순서: disaster_alert_id, sn, message, created_at, disaster_type, emergency_level,
     *         event_id, representative_sn
     */
    @Query(value = """
            SELECT a.disaster_alert_id, a.sn, a.message, a.created_at, a.disaster_type, a.emergency_level,
                   a.event_id,
                   (SELECT r.sn FROM disaster_alert r
                    WHERE r.event_id = a.event_id
                    ORDER BY r.created_at, r.sn
                    LIMIT 1) AS representative_sn
            FROM disaster_alert a
            WHERE a.sn = :sn
            """, nativeQuery = true)
    List<Object[]> findSnLookupRows(@org.springframework.data.repository.query.Param("sn") Long sn);

    @Query("SELECT d.sn FROM DisasterAlert d WHERE d.sn IN :snList")
    List<Long> findExistingSn(@Param("snList") List<Long> snList);

    /**
     * alert_kind 가 비어 있는(미분류) 알림 id 를 오름차순으로. 분류 백필 도구의 대상 목록이다.
     */
    @Query("SELECT d.id FROM DisasterAlert d WHERE d.alertKind IS NULL ORDER BY d.id")
    List<Long> findUnclassifiedIds();

    /**
     * alert_kind 만 직접 UPDATE — findById 후 save(merge) 하면 detached 엔티티의 지연 로딩
     * 컬렉션(disasterAlertRegions)을 건드리려다 LazyInitializationException이 난다
     * (2026-10-23 실측, 100% 재현). 이 한 컬럼만 바꾸는 거라 엔티티를 읽어올 필요 자체가 없다.
     */
    @Modifying
    @Transactional
    @Query("UPDATE DisasterAlert d SET d.alertKind = :kind WHERE d.id = :id")
    void updateAlertKind(@Param("id") Long id, @Param("kind") AlertKind kind);

    /**
     * id 목록의 알림 요약(id·원문·발송 시각·유형)을 한 번에. 관리자 평가 셋 라벨 한 페이지(최대 알림 200건)의 원문을 N+1 없이 읽는 용도다.
     * 없는 id 는 결과에서 빠진다.
     */
    @Query("""
              SELECT new com.disaster.alert.alertapi.domain.disasteralert.dto.AlertSummaryDto(
                  d.id, d.message, d.createdAt, d.disasterType)
              FROM DisasterAlert d
              WHERE d.id IN :ids
            """)
    List<AlertSummaryDto> findSummariesByIds(@Param("ids") Collection<Long> ids);

    @Query("SELECT d.legalDistrict.name FROM DisasterAlertRegion d WHERE d.disasterAlert.id = :id")
    List<String> legalDistrictNamesByAlertId(Long id);

    /**
     * 한 재난문자에 연결된 모든 법정동 코드를 순서대로 조회.
     * 다국어 응답에서 {@code legal_district_translation} 조회용 키로 사용.
     */
    @Query("SELECT d.legalDistrict.code FROM DisasterAlertRegion d WHERE d.disasterAlert.id = :id")
    List<String> legalDistrictCodesByAlertId(Long id);

    /**
     * 여러 재난문자의 (alertId, legalDistrictCode) 쌍을 한 번에 조회.
     * 목록 응답에서 지역명 번역을 일괄 적용하기 위한 N+1 방지용 쿼리.
     *
     * <p>반환: Object[] {alertId, code} — 호출 측에서 Map 으로 변환해 사용.
     */
    @Query("""
              SELECT d.disasterAlert.id, d.legalDistrict.code
              FROM DisasterAlertRegion d
              WHERE d.disasterAlert.id IN :ids
            """)
    List<Object[]> findAlertIdAndCodePairs(@Param("ids") List<Long> ids);

    /**
     * 여러 재난문자의 (alertId, 법정동 이름) 쌍을 한 번에 조회.
     * 이벤트 타임라인에서 알림별 지역명을 N+1 없이 채우기 위한 batch 쿼리.
     */
    @Query("""
              SELECT d.disasterAlert.id, d.legalDistrict.name
              FROM DisasterAlertRegion d
              WHERE d.disasterAlert.id IN :ids
            """)
    List<Object[]> findAlertIdAndRegionNamePairs(@Param("ids") List<Long> ids);


    /**
     * 최신 알림 N건. 지역 조인 + GROUP BY 를 전체 테이블에 먼저 돌리면 LIMIT 5 여도 6만 건을
     * 전부 집계한 뒤 자르게 되므로(EXPLAIN ANALYZE 201.8ms), 최신 ID N개를 먼저 뽑고
     * 그 ID 에 대해서만 지역을 조인한다 (7.8ms, created_at 인덱스 적용 시 0.1ms).
     */
    default List<LatestAlertResponse> latestAlerts(Pageable pageable) {
        List<Long> ids = latestAlertIds(pageable);
        return ids.isEmpty() ? List.of() : latestAlertsByIds(ids);
    }

    @Query("select d.id from DisasterAlert d order by d.createdAt desc")
    List<Long> latestAlertIds(Pageable pageable);

    @Query("""
              select new com.disaster.alert.alertapi.domain.disasteralert.dto.LatestAlertResponse(
                d.id,
                d.message,
                d.disasterType,
                d.createdAt,
                coalesce(d.originalRegion, min(ld.name))
              )
              from DisasterAlert d
              left join d.disasterAlertRegions r
              left join r.legalDistrict ld
              where d.id in :ids
              group by d.id, d.message, d.createdAt, d.disasterType, d.originalRegion
              order by d.createdAt desc
            """)
    List<LatestAlertResponse> latestAlertsByIds(@Param("ids") List<Long> ids);

    /**
     * 주어진 시각 이후에 들어온 재난문자 수를 센다.
     * <p>예: 2026-12-18T00:00 → 12월 18일 0시부터 지금까지의 건수(대시보드 최근 7일)
     *
     * <p>{@code createdAt}은 타임존 정보 없는 TIMESTAMP에 KST 벽시계 값으로 저장되므로,
     * DB 세션 타임존(기본 UTC)에 좌우되는 {@code CURRENT_DATE} 대신 호출 측에서
     * KST 기준 자정 시각을 명시적으로 계산해 넘긴다 (자정~오전 9시 사이에 전날 데이터까지
     * "오늘"로 잘못 카운트되던 버그 수정). 시작 시각은 {@code DashboardWindow} 가 만든다.
     */
    @Query("select count(d) from DisasterAlert d where d.createdAt >= :since")
    long countCreatedSince(@Param("since") LocalDateTime since);
}
