package com.disaster.alert.alertapi.domain.member.controller;

import com.disaster.alert.alertapi.global.dto.ApiResponse;
import com.disaster.alert.alertapi.domain.member.dto.MemberInfoResponse;
import com.disaster.alert.alertapi.domain.member.dto.MemberResponse;
import com.disaster.alert.alertapi.domain.member.dto.MemberUpdateRequest;
import com.disaster.alert.alertapi.domain.member.service.MemberDetails;
import com.disaster.alert.alertapi.domain.member.service.MemberService;
import com.disaster.alert.alertapi.global.util.CookieUtil;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/members")
public class MemberController {
    private final MemberService memberService;

    @Value("${cookie.secure:true}")
    private boolean isSecureCookie;

    @Value("${cookie.domain:}")
    private String cookieDomain;

    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    @GetMapping("/me")
    public ResponseEntity<ApiResponse<MemberInfoResponse>> getMyInfo(@AuthenticationPrincipal MemberDetails memberDetails) {
        MemberInfoResponse response = memberService.getMemberInfo(memberDetails.member().getId());
        return ResponseEntity.ok(ApiResponse.success(response));
    }

    @GetMapping("/check-nickname")
    public ResponseEntity<ApiResponse<Void>> checkNickname(@RequestParam String nickname) {
        memberService.isNicknameDuplicate(nickname);
        return ResponseEntity.ok(
                ApiResponse.success( "사용 가능한 닉네임입니다.", null)
        );
    }

    @PreAuthorize("#id == principal.id or hasRole('ADMIN')")
    @PatchMapping("/{id}")
    public ResponseEntity<MemberResponse> update(@PathVariable Long id,
                                                 @RequestBody @Valid MemberUpdateRequest request) {
        MemberResponse response = memberService.updateMember(id, request);
        return ResponseEntity.ok(response);
    }

    /**
     * 회원을 탈퇴시킨다. 본인 요청이면 로그인 쿠키도 지운다.
     * <p>예: 7번이 DELETE /members/7 → 204 + 쿠키 만료, 관리자 1번이 DELETE /members/7 → 204, 관리자 쿠키는 그대로
     */
    @PreAuthorize("#id == principal.id or hasRole('ADMIN')")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id,
                                       @AuthenticationPrincipal MemberDetails requester,
                                       HttpServletResponse response) {
        memberService.withdraw(id);
        if (id.equals(requester.getId())) {
            CookieUtil.expireAuthCookies(response, isSecureCookie, cookieDomain);
        }
        return ResponseEntity.noContent().build();
    }
}
