package com.disaster.alert.alertapi.domain.news.controller;

import com.disaster.alert.alertapi.domain.news.dto.EventNewsResponse;
import com.disaster.alert.alertapi.domain.news.service.EventNewsService;
import com.disaster.alert.alertapi.global.dto.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 사건 관련 기사 API — 로그인 없이 GET 으로 읽는다(계약: specs/010-news-event-link/contracts/news-api.md).
 */
@RestController
@RequestMapping("/api/v1/news")
@RequiredArgsConstructor
public class NewsController {

    private final EventNewsService eventNewsService;

    /** sn 알림이 지금 속한 사건의 관련 기사. 없는 sn 은 404(DISASTER_ALERT_NOT_FOUND). */
    @GetMapping("/events/{sn}")
    public ResponseEntity<ApiResponse<EventNewsResponse>> eventNews(@PathVariable Long sn) {
        // 여기서 sn은 알람 번호. 대표 알람이 아니어도 되고, 같은 이벤트에 속한 알람이면 어느 번호든 된다.
        // 서버가 이벤트의 대표 알람(가장 먼저 발령된 알람) 번호를 찾아 그 번호로 기사를 저장·조회한다.
        // 이벤트 ID 는 재클러스터링 때 바뀔 수 있어 키로 쓰지 않는다.
        return ResponseEntity.ok(ApiResponse.success(eventNewsService.getNews(sn)));
    }
}
