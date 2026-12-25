package com.disaster.alert.alertapi.global.config;

import com.disaster.alert.alertapi.domain.member.service.CustomUserDetailsService;
import com.disaster.alert.alertapi.global.security.jwt.JwtAuthenticationFilter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.method.configuration.EnableGlobalMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Slf4j
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
@EnableGlobalMethodSecurity(prePostEnabled = true)
public class SecurityConfig {
    private final CustomUserDetailsService userDetailsService;
    private final BCryptPasswordEncoder passwordEncoder;
    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    @Bean
    /** OpenAPI 전용 체인 이후에 적용되는 일반 서비스 API 보안 체인. */
    @Order(3)
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/api/v1/auth/**").permitAll()
                        .requestMatchers("/api/v1/members/me").authenticated()
                        .requestMatchers("/api/v1/members/check-nickname").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/user-alerts/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/comments/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/community/**").permitAll()
                        .requestMatchers("/api/v1/alerts/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/events/**").permitAll()
                        // 재난 기록관 — 연구자·기자가 로그인 없이 인용하는 공개 기록(specs/007)
                        .requestMatchers(HttpMethod.GET, "/api/v1/archive/**").permitAll()
                        // 사건 관련 기사 — 사건 상세처럼 로그인 없이 읽는다(specs/010)
                        .requestMatchers(HttpMethod.GET, "/api/v1/news/**").permitAll()
                        .requestMatchers("/api/v1/districts/**").permitAll()
                        // 공개 후원자 목록과 Buy Me a Coffee 웹훅(서명으로 검증)
                        .requestMatchers(HttpMethod.GET, "/api/v1/supporters").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/supporters/webhook").permitAll()
                        // /api/v1/admin/** 은 인증만 여기서 요구하고(anyRequest().authenticated()),
                        // ADMIN 권한 검증은 각 컨트롤러의 @PreAuthorize("hasRole('ADMIN')")에서 수행.
                        // 게스트(비로그인) FCM 토큰 등록/삭제 — FcmTokenController에 @PreAuthorize 없이
                        // 공개로 의도된 엔드포인트인데, 필터 체인엔 permitAll이 빠져있어 anyRequest().authenticated()에
                        // 걸려 401이 나던 문제. /guest/link는 로그인 후에만 쓰는 별도 경로라 여기 포함 안 함.
                        .requestMatchers(HttpMethod.POST, "/api/v1/fcm-token/guest").permitAll()
                        .requestMatchers(HttpMethod.DELETE, "/api/v1/fcm-token/guest").permitAll()
                        .requestMatchers(
                                "/swagger-ui/**",
                                "/swagger-ui.html",
                                "/v3/api-docs/**"
                        ).permitAll()
                        .anyRequest().authenticated()
                )
                //401 403에 토큰을 재발급할수 있도록 메세지 리턴해줌
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) -> {
                            // 비로그인 사용자의 정상적인 401(예: 프론트 /auth/reissue 인터셉터)이
                            // 요청마다 찍혀서 INFO로 두면 로그가 금방 찬다 — DEBUG로.
                            // 어떤 엔드포인트에서 401이 몰리는지 진단하려고 요청 경로를 같이 남긴다.
                            log.debug("{} {} - {}", request.getMethod(), request.getRequestURI(), authException.getMessage());
                            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED); // 401
                            response.setContentType("application/json");
                            response.getWriter().write("{\"message\":\"UNAUTHORIZED\"}");
                        })
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            log.debug("{} {} - {}", request.getMethod(), request.getRequestURI(), accessDeniedException.getMessage());
                            response.setStatus(HttpServletResponse.SC_FORBIDDEN); // 403
                            response.setContentType("application/json");
                            response.getWriter().write("{\"message\":\"FORBIDDEN\"}");
                        })
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .authenticationManager(authenticationManager())
                .build();
    }

    @Bean
    public AuthenticationManager authenticationManager() {
        DaoAuthenticationProvider authenticationProvider = new DaoAuthenticationProvider(passwordEncoder);
        authenticationProvider.setUserDetailsService(userDetailsService);
        return new ProviderManager(List.of(authenticationProvider));
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();

        config.setAllowedOriginPatterns(List.of(
                "https://*.vercel.app",
                "http://localhost:3000",
                "https://www.disaster-alert-archive.co.kr",
                "https://disaster-alert-archive.co.kr"

        ));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
