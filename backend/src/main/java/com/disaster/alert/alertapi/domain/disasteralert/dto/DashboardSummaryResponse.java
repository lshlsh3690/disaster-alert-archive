package com.disaster.alert.alertapi.domain.disasteralert.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class DashboardSummaryResponse {
    private long todayOfficialCount;
    private long todayUserCount;
    /** 최근 7일(KST 오늘 포함) 공식 재난문자 수 */
    private long weekOfficialCount;
    /** 최근 7일(KST 오늘 포함) 사용자 제보 수 */
    private long weekUserCount;
    private long totalUserCount;
    private long totalCombinedCount;
}
