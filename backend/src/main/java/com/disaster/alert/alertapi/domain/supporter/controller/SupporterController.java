package com.disaster.alert.alertapi.domain.supporter.controller;

import com.disaster.alert.alertapi.domain.supporter.dto.SupporterDtos;
import com.disaster.alert.alertapi.domain.supporter.service.SupporterService;
import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.global.dto.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/supporters")
@RequiredArgsConstructor
public class SupporterController {

    private static final int MAX_BODY_BYTES = 64 * 1024;

    private final SupporterService supporterService;

    @GetMapping
    public ResponseEntity<ApiResponse<SupporterDtos.ListResponse>> getSupporters() {
        return ResponseEntity.ok(ApiResponse.success(supporterService.getPublicSupporters()));
    }

    /** Buy Me a Coffee 가 부른다. 서명이 받은 바이트 그대로에 대한 것이라 DTO 로 받지 않는다. */
    @PostMapping("/webhook")
    public ResponseEntity<ApiResponse<Void>> receiveWebhook(
            HttpServletRequest request,
            @RequestHeader(value = "x-signature-sha256", required = false) String signature
    ) throws IOException {
        // 로그인 없이 열린 주소라 서명 확인 전에 큰 본문을 다 읽지 않는다
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) throw new CustomException(ErrorCode.WEBHOOK_PAYLOAD_TOO_LARGE);
        supporterService.receive(body, signature);
        return ResponseEntity.ok(ApiResponse.empty());
    }
}
