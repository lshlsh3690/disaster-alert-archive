package com.disaster.alert.alertapi.domain.supporter.repository;

import com.disaster.alert.alertapi.domain.supporter.model.Supporter;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SupporterRepository extends JpaRepository<Supporter, Long> {

    /**
     * 결제 ID 하나당 한 행. 재전송은 그대로 두고, 환불·숨김은 한 번 켜지면 꺼지지 않는다.
     * <p>예: 환불 이벤트가 먼저 오고 생성 이벤트가 늦게 와도 환불 상태로 남는다
     */
    @Modifying
    @Query(value = """
            INSERT INTO supporter (payment_id, name, supported_at, hidden, refunded)
            VALUES (:paymentId, :name, :supportedAt, :hidden, :refunded)
            ON CONFLICT (payment_id) DO UPDATE
            SET hidden = supporter.hidden OR excluded.hidden,
                refunded = supporter.refunded OR excluded.refunded
            """, nativeQuery = true)
    void upsert(@Param("paymentId") long paymentId, @Param("name") String name,
                @Param("supportedAt") Instant supportedAt, @Param("hidden") boolean hidden,
                @Param("refunded") boolean refunded);

    List<Supporter> findByHiddenFalseAndRefundedFalseOrderBySupportedAtDesc();
}
