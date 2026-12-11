package com.disaster.alert.alertapi.global.security.jwt;

import com.disaster.alert.alertapi.domain.member.service.CustomUserDetailsService;
import com.disaster.alert.alertapi.domain.member.service.MemberDetails;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
@RequiredArgsConstructor
@Slf4j
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtTokenProvider jwtTokenProvider;
    private final CustomUserDetailsService userDetailsService;


    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) throws ServletException {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) return true; // CORS preflight 요청은 필터링하지 않음
        String uri = request.getRequestURI();
        // 로그인·재발급·로그아웃은 로그인이 풀린 상태에서 쓴다. 남은 access cookie 가 잘못됐다고 막지 않는다
        if (uri.startsWith("/api/v1/auth/")) return true;
        return false;
    }

    // 모든 요청에 대해 필터는 지나가되, 토큰이 없으면 바로 다음 체인으로 넘깁니다.
    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {
        log.debug("JWT Authentication Filter invoked");

        String token = resolveToken(request);

        // 토큰이 없으면 다음 필터로
        if (token == null || token.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }

        if (!jwtTokenProvider.validateToken(token) || !jwtTokenProvider.isAccessToken(token)) {
            log.warn("유효하지 않은 토큰입니다.");
            unauthorized(response, "Invalid or expired access token");
            return;
        }

        Claims claims = jwtTokenProvider.getClaims(token);
        String email = claims.getSubject();

        UserDetails userDetails;
        try {
            userDetails = userDetailsService.loadUserByUsername(email);
        } catch (UsernameNotFoundException e) {
            // 탈퇴한 회원의 다른 기기에 남은 access token — 비로그인으로 넘겨 공개 API 는 쓸 수 있게 한다
            log.warn("없는 회원의 토큰입니다.");
            filterChain.doFilter(request, response);
            return;
        }
        log.info(userDetails.toString());

        // 같은 이메일로 재가입한 새 회원을 옛 토큰으로 인증하지 않는다
        Long memberId = ((MemberDetails) userDetails).getId();
        if (claims.get("memberId", Number.class).longValue() != memberId) {
            log.warn("토큰의 회원과 현재 회원이 다릅니다.");
            filterChain.doFilter(request, response);
            return;
        }

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        userDetails,
                        null,
                        userDetails.getAuthorities()
                );
        SecurityContextHolder.getContext().setAuthentication(authentication);

        filterChain.doFilter(request, response);
    }

    private String resolveToken(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();

        if (request.getCookies() != null) {
            for (Cookie c : cookies) {
                if ("accessToken".equals(c.getName()) && c.getValue() != null && !c.getValue().isBlank()) {
                    return c.getValue();
                }
            }
        }
        return null;
    }

    private void unauthorized(HttpServletResponse response, String msg) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED); // 401
        response.setContentType("application/json");
        response.getWriter().write("{\"message\":\"" + msg + "\"}");
    }


}