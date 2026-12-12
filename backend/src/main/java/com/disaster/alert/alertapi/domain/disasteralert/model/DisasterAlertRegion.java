package com.disaster.alert.alertapi.domain.disasteralert.model;

import com.disaster.alert.alertapi.domain.disasteralert.dto.DisasterAlertResponseDto;
import com.disaster.alert.alertapi.domain.legaldistrict.model.LegalDistrict;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Cascade;

/**
 * 알림 한 통과 법정동 한 곳의 연결 한 건을 나타내는 중간 엔티티(disaster_alert_region 테이블의 한 행).
 * <p>예: 알림 101이 연천군·파주시에 걸리면 → (101, 연천군 코드), (101, 파주시 코드) 두 행
 */
@Entity
@Table(name = "disaster_alert_region")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class DisasterAlertRegion {                                                   // 알림과 지역은 다대다 관계.
    @EmbeddedId                                                                      // 기본키를 (알림 id + 법정동 코드) 두 칼럼 묶음으로 쓴다
    private DisasterAlertRegionId id = new DisasterAlertRegionId();                  // 빈 묶음으로 시작해 알림 id·법정동 코드를 따로 채운다

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "disaster_alert_id", insertable = false, updatable = false)   // 값은 기본키(id)가 저장하므로 읽기만 한다
    private DisasterAlert disasterAlert;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "legal_district_code", insertable = false, updatable = false) // 위와 같이 읽기만 한다
    private LegalDistrict legalDistrict;

    /**
     * 저장 직전에 기본키의 알림 id 를 채운다.
     * <p>예: 알림을 먼저 저장해 id 101 이 생긴 뒤 이 행을 저장하면 → 기본키의 알림 id 가 101 이 된다
     */
    @PrePersist
    void prePersist() {
        if (this.id.getAlertId() == null && this.disasterAlert != null) {            // 알림 id 가 비어 있고 알림이 연결돼 있으면
            this.id.setAlertId(this.disasterAlert.getId());                          // 저장된 알림의 id 를 기본키에 옮겨 적는다
        }
    }

    /**
     * 법정동 엔티티로 연결을 만든다. 기본키의 법정동 코드는 채우지 않고, 지금 호출하는 곳이 없다.
     * <p>예: new DisasterAlertRegion(알림, 법정동) → 알림·법정동 객체만 들어 있고 기본키의 법정동 코드는 비어 있다
     */
    public DisasterAlertRegion(DisasterAlert alert, LegalDistrict district) {
        this.disasterAlert = alert;
        this.legalDistrict = district;
    }

    /**
     * 법정동 코드 문자열만으로 연결을 만든다(법정동 조회 없음). DisasterAlert.addRegionCode 가 쓴다.
     * <p>예: new DisasterAlertRegion(알림, "4886000000") → 기본키의 법정동 코드가 4886000000 이 된다
     */
    public DisasterAlertRegion(DisasterAlert alert, String code){
        this.disasterAlert = alert;
        this.id.setDistrictCode(code);
    }
}
