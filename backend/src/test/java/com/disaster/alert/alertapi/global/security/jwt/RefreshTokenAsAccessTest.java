package com.disaster.alert.alertapi.global.security.jwt;

import com.disaster.alert.alertapi.domain.member.service.CustomUserDetailsService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 실제 발급기로 만든 토큰을 필터에 넣는다. */
class RefreshTokenAsAccessTest {

    private final JwtTokenProvider provider = new JwtTokenProvider();
    private JwtAuthenticationFilter filter;
    private CustomUserDetailsService users;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(provider, "secretKey", "test-secret-key-test-secret-key-test-secret-key");
        ReflectionTestUtils.setField(provider, "accessTokenExpiration", 3600L);
        ReflectionTestUtils.setField(provider, "refreshTokenExpiration", 604800L);
        provider.init();
        users = mock(CustomUserDetailsService.class);
        when(users.loadUserByUsername(anyString()))
                .thenReturn(User.withUsername("a@example.com").password("x").authorities("ROLE_USER").build());
        filter = new JwtAuthenticationFilter(provider, users);
        SecurityContextHolder.clearContext();
    }

    @Test
    void access_token_은_인증된다() throws Exception {
        MockHttpServletResponse response = filterWithToken(provider.generateToken(1L, "a@example.com", "USER"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
    }

    @Test
    void refresh_token_은_access_cookie_에_넣어도_401() throws Exception {
        MockHttpServletResponse response = filterWithToken(provider.generateRefreshToken("a@example.com"));

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void 탈퇴해_없어진_회원의_토큰은_비로그인_요청으로_다룬다() throws Exception {
        when(users.loadUserByUsername(anyString())).thenThrow(new UsernameNotFoundException("없음"));

        MockHttpServletResponse response = filterWithToken(provider.generateToken(1L, "a@example.com", "USER"));

        assertThat(response.getStatus()).isEqualTo(200);   // 공개 API 는 그대로, 보호 API 는 Spring Security 가 401
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    void 같은_순간에_발급한_refresh_token_도_서로_다르다() {
        assertThat(provider.generateRefreshToken("a@example.com"))
                .isNotEqualTo(provider.generateRefreshToken("a@example.com"));
    }

    private MockHttpServletResponse filterWithToken(String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/members/me");
        request.setCookies(new Cookie("accessToken", token));
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
