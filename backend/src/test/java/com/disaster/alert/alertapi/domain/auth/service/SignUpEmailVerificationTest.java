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
        assertThatThrownBy(() -> authService.signUp(request))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED));
        verifyNoInteractions(memberService);
    }

    @Test
    void 코드를_맞히면_가입되고_인증은_한_번만_쓴다() {
        store.save("a@example.com", "123456");
        authService.verifyEmailCode("a@example.com", "123456");

        authService.signUp(request);

        verify(memberService).create(request);
        assertThatThrownBy(() -> authService.signUp(request)).isInstanceOf(CustomException.class);
    }

    @Test
    void 가입이_실패하면_다시_인증하지_않고_재시도할_수_있다() {
        store.save("a@example.com", "123456");
        authService.verifyEmailCode("a@example.com", "123456");
        when(memberService.create(request))
                .thenThrow(new CustomException(ErrorCode.DUPLICATE_NICKNAME))
                .thenReturn(null);

        assertThatThrownBy(() -> authService.signUp(request)).isInstanceOf(CustomException.class);
        authService.signUp(request);

        verify(memberService, times(2)).create(request);
    }
}
