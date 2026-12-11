package com.disaster.alert.alertapi.domain.member.controller;

import com.disaster.alert.alertapi.domain.member.model.Member;
import com.disaster.alert.alertapi.domain.member.model.MemberRole;
import com.disaster.alert.alertapi.domain.member.service.MemberDetails;
import com.disaster.alert.alertapi.domain.member.service.MemberService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 본인이 탈퇴하면 로그인 쿠키가 지워지고, 관리자가 남을 지우면 관리자 쿠키는 그대로다. */
class MemberWithdrawCookieTest {

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new MemberController(mock(MemberService.class)))
            .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
            .build();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 본인이_탈퇴하면_access_refresh_쿠키를_만료시킨다() throws Exception {
        loginAs(7L, MemberRole.USER);

        List<String> cookies = mvc.perform(delete("/api/v1/members/7"))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getHeaders("Set-Cookie");

        assertThat(cookies).anySatisfy(c -> assertThat(c).startsWith("accessToken=;").contains("Max-Age=0"));
        assertThat(cookies).anySatisfy(c -> assertThat(c).startsWith("refreshToken=;").contains("Max-Age=0"));
    }

    @Test
    void 관리자가_다른_회원을_지우면_쿠키를_건드리지_않는다() throws Exception {
        loginAs(1L, MemberRole.ADMIN);

        List<String> cookies = mvc.perform(delete("/api/v1/members/7"))
                .andExpect(status().isNoContent())
                .andReturn().getResponse().getHeaders("Set-Cookie");

        assertThat(cookies).isEmpty();
    }

    private static void loginAs(Long id, MemberRole role) {
        MemberDetails principal = new MemberDetails(Member.builder()
                .id(id).email(id + "@example.com").password("x").nickname("n" + id).role(role).build());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }
}
