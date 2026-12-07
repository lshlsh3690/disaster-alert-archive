package com.disaster.alert.alertapi.domain.disasteralert.repository;

import com.disaster.alert.alertapi.domain.disasteralert.dto.AlertSearchRequest;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterLevel;
import com.querydsl.jpa.impl.JPAQueryFactory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 검색 조건 객체는 /stats 캐시의 키다. 조회 중에 바꾸면 메모리 캐시의 키 해시가 어긋나
 * 같은 요청이 캐시를 못 타고 항목이 남는다. 쿼리는 실행하지 않고 인자가 그대로인지만 본다.
 */
class SigunguBreakdownRequestTest {

    private final DisasterAlertRepositoryImpl repository =
            new DisasterAlertRepositoryImpl(
            new JPAQueryFactory(Mockito.mock(EntityManager.class, Mockito.RETURNS_DEEP_STUBS)));

    @Test
    void 시군구_breakdown_조회는_검색조건을_바꾸지_않는다() {
        AlertSearchRequest request = AlertSearchRequest.builder().region("서울").level(DisasterLevel.LEVEL_1).build();

        repository.getStatsSigunguBreakdown(request);

        assertThat(request.getLevel()).isEqualTo(DisasterLevel.LEVEL_1);
    }
}
