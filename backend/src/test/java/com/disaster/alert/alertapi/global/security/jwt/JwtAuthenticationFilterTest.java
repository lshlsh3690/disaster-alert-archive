package com.disaster.alert.alertapi.global.security.jwt;

import com.disaster.alert.alertapi.domain.auth.service.TokenBlacklistService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class JwtAuthenticationFilterTest {

    private final JwtTokenProvider jwtTokenProvider = mock(JwtTokenProvider.class);
    private final TokenBlacklistService blacklist = mock(TokenBlacklistService.class);
    private final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtTokenProvider, null, blacklist);

    @Test
    void 검증에_실패한_토큰은_블랙리스트를_조회하지_않고_401() throws Exception {
        when(jwtTokenProvider.validateToken("broken")).thenReturn(false);

        MockHttpServletResponse response = filterWithToken("broken");

        assertThat(response.getStatus()).isEqualTo(401);
        verifyNoInteractions(blacklist);
    }

    @Test
    void 검증을_통과해도_블랙리스트_토큰은_401이고_인증하지_않는다() throws Exception {
        when(jwtTokenProvider.validateToken("logged-out")).thenReturn(true);
        when(jwtTokenProvider.isAccessToken("logged-out")).thenReturn(true);
        when(blacklist.isBlacklisted("logged-out")).thenReturn(true);

        MockHttpServletResponse response = filterWithToken("logged-out");

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    private MockHttpServletResponse filterWithToken(String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/members/me");
        request.setCookies(new Cookie("accessToken", token));
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
