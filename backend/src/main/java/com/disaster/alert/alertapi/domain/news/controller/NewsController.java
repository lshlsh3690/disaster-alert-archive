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
        return ResponseEntity.ok(ApiResponse.success(eventNewsService.getNews(sn)));
    }
}
