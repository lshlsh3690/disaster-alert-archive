package com.disaster.alert.alertapi.domain.auth.controller;

import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.member.dto.*;
import com.disaster.alert.alertapi.global.dto.ApiResponse;
import com.disaster.alert.alertapi.domain.auth.dto.EmailCodeVerificationRequest;
import com.disaster.alert.alertapi.domain.auth.dto.EmailVerificationRequest;
import com.disaster.alert.alertapi.domain.auth.dto.ReissueResponse;
import com.disaster.alert.alertapi.domain.auth.service.AuthService;
import com.disaster.alert.alertapi.domain.auth.service.EmailVerificationCodeStore;
import com.disaster.alert.alertapi.global.util.CookieUtil;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;


import java.time.Duration;


@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Slf4j
public class AuthController {
    private final AuthService authService;
    @org.springframework.beans.factory.annotation.Value("${cookie.secure:true}")
    private boolean isSecureCookie; // 운영 true, 로컬 false

    @Value("${cookie.domain:}")
    private String cookieDomain;

    private static final String SIGNUP_PROOF_COOKIE = "signupProof";

    private String signupProofCookie(String value, Duration maxAge) {
        return CookieUtil.buildCookie(SIGNUP_PROOF_COOKIE, value, maxAge, isSecureCookie, cookieDomain).toString();
    }

    @PostMapping("/login")
    public ResponseEntity<ApiResponse<LoginResponse>> login(@Valid @RequestBody LoginRequest request,
                                                            HttpServletResponse response) {
        LoginResponse loginResponse = authService.login(request);

        var accessCookie = CookieUtil.buildCookie("accessToken", loginResponse.getAccessToken(), Duration.ofHours(1), isSecureCookie, cookieDomain);
        var refreshCookie = CookieUtil.buildCookie("refreshToken", loginResponse.getRefreshToken(), Duration.ofDays(7), isSecureCookie,cookieDomain);

        response.addHeader("Set-Cookie", accessCookie.toString());
        response.addHeader("Set-Cookie", refreshCookie.toString());

        return ResponseEntity.ok(ApiResponse.success(
                loginResponse
        ));
    }

    @PostMapping("/signup")
    public ApiResponse<MemberDtos.Response> signUp(@Valid @RequestBody MemberDtos.CreateRequest request,
                                                   @CookieValue(value = SIGNUP_PROOF_COOKIE, required = false) String proof,
                                                   HttpServletResponse response) {
        log.info(request.toString());
        MemberDtos.Response member = authService.signUp(request, proof);
        response.addHeader("Set-Cookie", signupProofCookie("", Duration.ZERO));
        return ApiResponse.success(member);
    }

    @PostMapping("/reissue")
    public ResponseEntity<ReissueResponse> reissue(@CookieValue(value = "refreshToken", required = false) String refreshToken,
                                                   HttpServletResponse response) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new CustomException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        ReissueResponse reissue = authService.reissue(refreshToken);

        var accessCookie = CookieUtil.buildCookie("accessToken", reissue.accessToken(), Duration.ofHours(1), isSecureCookie,cookieDomain);
        var refreshCookie = CookieUtil.buildCookie("refreshToken", reissue.refreshToken(), Duration.ofDays(7), isSecureCookie,cookieDomain);

        response.addHeader("Set-Cookie", accessCookie.toString());
        response.addHeader("Set-Cookie", refreshCookie.toString());

        return ResponseEntity.ok(reissue);
    }

    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(@CookieValue(value = "refreshToken", required = false) String refreshToken,
                                       HttpServletResponse response) {
        authService.logout(refreshToken);
        var expired = Duration.ZERO;
        response.addHeader("Set-Cookie", CookieUtil.buildCookie("accessToken",  "", expired, isSecureCookie,cookieDomain).toString());
        response.addHeader("Set-Cookie", CookieUtil.buildCookie("refreshToken", "", expired, isSecureCookie,cookieDomain).toString());
        return ResponseEntity.ok(ApiResponse.empty());
    }

    @PostMapping("/email/verify")
    public ResponseEntity<ApiResponse<Void>> sendVerificationEmail(@RequestBody @Valid EmailVerificationRequest request) {
        authService.sendVerificationEmail(request.email());
        return ResponseEntity.ok(ApiResponse.success(
                "인증 코드가 이메일로 전송되었습니다. 이메일을 확인해주세요.",
                null
        ));
    }

    @PostMapping("/email/verify/code")
    public ResponseEntity<ApiResponse<Void>> verifyEmail(@RequestBody EmailCodeVerificationRequest request,
                                                         HttpServletResponse response) {
        String proof = authService.verifyEmailCode(request.email(), request.code());
        // 이 브라우저만 가입할 수 있게 증명값을 httpOnly 쿠키로 준다
        response.addHeader("Set-Cookie", signupProofCookie(proof, EmailVerificationCodeStore.VERIFIED_TTL));
        return ResponseEntity.ok(ApiResponse.success(
                "이메일 인증이 완료되었습니다.",
                null
        ));
    }
}
