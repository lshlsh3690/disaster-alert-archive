package com.disaster.alert.alertapi.domain.auth.service;

import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 이메일 인증 코드 확인. 저장소만 실제 객체이고 나머지 협력자는 쓰지 않는다. */
class EmailCodeVerifyTest {

    private final EmailVerificationCodeStore store = new EmailVerificationCodeStore();
    private final AuthService authService = new AuthService(null, null, null, null, null, store, null);

    @Test
    void 맞는_코드는_통과한다() {
        store.save("a@example.com", "123456");

        assertThatCode(() -> authService.verifyEmailCode("a@example.com", "123456")).doesNotThrowAnyException();
    }

    @Test
    void 코드가_없는_요청은_인증코드_오류다() {
        store.save("a@example.com", "123456");

        assertInvalidCode("a@example.com", null);
        assertInvalidCode("none@example.com", null);
    }

    private void assertInvalidCode(String email, String code) {
        assertThatThrownBy(() -> authService.verifyEmailCode(email, code))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> org.assertj.core.api.Assertions.assertThat(e.getErrorCode())
                                .isEqualTo(ErrorCode.INVALID_EMAIL_VERIFICATION_CODE));
    }
}
