package com.disaster.alert.alertapi.domain.auth.controller;

import com.disaster.alert.alertapi.domain.auth.service.AuthService;
import com.disaster.alert.alertapi.domain.auth.service.EmailVerificationCodeStore;
import com.disaster.alert.alertapi.domain.member.service.MemberService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 코드 확인 응답의 쿠키가 가입 요청까지 이어지는지 본다. EmailVerificationCodeStore 는 save 가 public 이라 실제 객체를 쓴다. */
class SignupProofCookieTest {

    private final EmailVerificationCodeStore store = new EmailVerificationCodeStore();
    private final MemberService memberService = mock(MemberService.class);

    @Test
    void 코드를_확인한_브라우저의_쿠키로_가입한다() throws Exception {
        AuthController controller = new AuthController(
                new AuthService(null, memberService, null, null, store, null));
        ReflectionTestUtils.setField(controller, "cookieDomain", "");
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
        store.save("a@example.com", "123456");

        Cookie proof = mvc.perform(post("/api/v1/auth/email/verify/code").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"a@example.com\",\"code\":\"123456\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("signupProof");

        assertThat(proof).isNotNull();
        assertThat(proof.isHttpOnly()).isTrue();
        mvc.perform(post("/api/v1/auth/signup").cookie(proof).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"a@example.com\",\"password\":\"Passw0rd!123\","
                                + "\"confirmPassword\":\"Passw0rd!123\",\"nickname\":\"가입자\"}"))
                .andExpect(status().isOk());
        verify(memberService).create(any());
    }
}
