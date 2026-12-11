package com.disaster.alert.alertapi.domain.auth.service;

import com.disaster.alert.alertapi.domain.auth.dto.ReissueRequest;
import com.disaster.alert.alertapi.domain.auth.dto.ReissueResponse;
import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.member.dto.*;
import com.disaster.alert.alertapi.global.testsupport.IntegrationTest;
import lombok.extern.slf4j.Slf4j;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.*;

@IntegrationTest
@Slf4j
class AuthServiceTest {
    @Autowired
    private AuthService authService;

    @Autowired
    private EmailVerificationCodeStore emailVerificationCodeStore;


    @Test
    @Transactional
    @DisplayName("리프레쉬 토큰 재발급 성공 테스트")
    void reissue() {
        String email = "reissue-test@example.com";
        emailVerificationCodeStore.save(email, "123456");
        String proof = authService.verifyEmailCode(email, "123456");
        authService.signUp(MemberDtos.CreateRequest.builder()
                .email(email).password("reissue1234").confirmPassword("reissue1234").nickname("재발급테스트").build(), proof);
        LoginRequest loginRequest = new LoginRequest(email, "reissue1234");
        LoginResponse login = authService.login(loginRequest);

        assertTrue(login.getRefreshToken() != null, "Refresh Token이 발급되어야 합니다.");

        ReissueRequest reissueRequest = new ReissueRequest(login.getRefreshToken());
        ReissueResponse reissue = authService.reissue(reissueRequest.refreshToken());

        log.info("ReissueResponse: {}", reissue);
    }

    @Test
    @Transactional
    void 이메일_인증후_회원가입_성공() {
        // given
        String email = "test1234@example.com";
        String password = "securePassword123";

        String nickname = "tester";
        String name = "홍길동";

        emailVerificationCodeStore.save(email, "123456");
        String proof = authService.verifyEmailCode(email, "123456");

        MemberDtos.Response response = authService.signUp(MemberDtos.CreateRequest.builder()
                .email(email)
                .password(password)
                .nickname(nickname)
                .confirmPassword(password)
                .build(), proof);

        // then
        assertThat(response).isNotNull();
        assertThat(response.getId()).isNotNull();    // 실제 DB에 저장된 멤버 ID 반환되었는지
    }

    @Test
    @Transactional
    void 이메일_인증안된_상태에서_회원가입_실패() {
        // given
        String email = "failtest@example.com";
        String password = "fail1234";
        String nickname = "noverify";
        String name = "이탈자";

        // 인증 여부를 설정하지 않음
        MemberDtos.CreateRequest request = MemberDtos.CreateRequest.builder()
                .email(email)
                .password(password)
                .confirmPassword(password)
                .nickname(nickname)
                .build();

        // when & then
        assertThatThrownBy(() -> authService.signUp(request, null))
                .isInstanceOf(CustomException.class)
                .hasMessageContaining("이메일 인증이 완료되지 않았습니다.");
    }
}