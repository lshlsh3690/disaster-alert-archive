package com.disaster.alert.alertapi.domain.auth.service;

import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.member.dto.MemberDtos;
import com.disaster.alert.alertapi.domain.member.service.MemberService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class SignUpEmailVerificationTest {

    private final EmailVerificationCodeStore store = new EmailVerificationCodeStore();
    private final MemberService memberService = mock(MemberService.class);
    private final AuthService authService = new AuthService(null, memberService, null, null, store, null);

    private final MemberDtos.CreateRequest request = MemberDtos.CreateRequest.builder()
            .email("a@example.com").password("Passw0rd!123").confirmPassword("Passw0rd!123").nickname("가입자").build();

    @Test
    void 이메일을_인증하지_않으면_가입되지_않는다() {
        assertRejected(null);
        verifyNoInteractions(memberService);
    }

    @Test
    void 인증한_요청자가_아니면_같은_이메일로_가입할_수_없다() {
        verifyEmail();

        assertRejected(null);
        assertRejected("남이-지어낸-값");
        verifyNoInteractions(memberService);
    }

    @Test
    void 코드를_맞히면_가입되고_인증은_한_번만_쓴다() {
        String proof = verifyEmail();

        authService.signUp(request, proof);

        verify(memberService).create(request);
        assertRejected(proof);
    }

    @Test
    void 가입이_실패하면_다시_인증하지_않고_재시도할_수_있다() {
        String proof = verifyEmail();
        when(memberService.create(request))
                .thenThrow(new CustomException(ErrorCode.DUPLICATE_NICKNAME))
                .thenReturn(null);

        assertThatThrownBy(() -> authService.signUp(request, proof)).isInstanceOf(CustomException.class);
        authService.signUp(request, proof);

        verify(memberService, times(2)).create(request);
    }

    private String verifyEmail() {
        store.save("a@example.com", "123456");
        return authService.verifyEmailCode("a@example.com", "123456");
    }

    private void assertRejected(String proof) {
        assertThatThrownBy(() -> authService.signUp(request, proof))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED));
    }
}
