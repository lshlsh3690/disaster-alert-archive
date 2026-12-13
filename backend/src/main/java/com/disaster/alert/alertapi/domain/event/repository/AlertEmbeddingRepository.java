package com.disaster.alert.alertapi.domain.event.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * disaster_alert.embedding_qwen3 컬럼(Qwen3-Embedding-0.6B, 1024차원) 전용 native 접근.
 * 옛 embedding 컬럼(text-embedding-3-small, 1536차원)은 되돌리기용으로 DB 에만 남아 있고 코드는 읽지 않는다.
 *
 * <p>임베딩 컬럼은 JPA 엔티티({@code DisasterAlert})에 매핑하지 않는다. 이유:
 * <ul>
 *   <li>pgvector 의 {@code vector(1024)} 타입은 Hibernate 가 기본 인식 못 함 (별도 UserType 필요)</li>
 *   <li>읽기는 native distance 쿼리({@link DisasterEventRepository}) 로만 발생</li>
 *   <li>쓰기는 이 클래스의 명시적 UPDATE 로만 발생</li>
 * </ul>
 *
 * <p>JPA validate 모드는 엔티티에서 매핑하지 않은 DB 컬럼을 문제삼지 않는다.
 */
@Repository
@RequiredArgsConstructor
public class AlertEmbeddingRepository {

    private final JdbcTemplate jdbcTemplate;

    // 조건은 ClusteringDailyCheckService 의 COUNT_NO_EMBEDDING 과 같아야 한다
    private static final String REFRESH_NO_EMBEDDING_COUNT = """
            UPDATE clustering_daily_check c
            SET no_embedding_count = (
                SELECT COUNT(*) FROM disaster_alert a
                WHERE a.created_at >= c.check_date AND a.created_at < c.check_date + 1
                  AND a.alert_kind = 'INCIDENT' AND a.embedding_qwen3 IS NULL)
            FROM disaster_alert t
            WHERE t.disaster_alert_id = ? AND c.check_date = CAST(t.created_at AS date)
            """;

    /**
     * 임베딩을 저장하고, 그 알림 날짜의 일일 검사 기록이 있으면 "임베딩 없음" 건수를 다시 센다.
     * <p>예: 11-26 기록이 1건일 때 그날의 빈 임베딩을 채우면 → 0건
     */
    public void updateEmbedding(Long alertId, String embedding) {
        jdbcTemplate.update(
                "UPDATE disaster_alert SET embedding_qwen3 = CAST(? AS vector) WHERE disaster_alert_id = ?",
                embedding, alertId
        );
        jdbcTemplate.update(REFRESH_NO_EMBEDDING_COUNT, alertId);
    }

    /**
     * 저장된 임베딩을 pgvector text 표현("[0.1,0.2,...]")으로 조회. 없으면 null.
     *
     * <p>재클러스터링(임계값 튜닝) 시 임베딩 서버 재호출 없이 저장된 벡터를 그대로 후보 검색에 쓰기 위함.
     */
    public String findEmbeddingText(Long alertId) {
        var result = jdbcTemplate.query(
                "SELECT embedding_qwen3::text FROM disaster_alert WHERE disaster_alert_id = ?",
                (rs, rowNum) -> rs.getString(1),
                alertId
        );
        return result.isEmpty() ? null : result.get(0);
    }
}
