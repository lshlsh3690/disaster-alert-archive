package com.disaster.alert.alertapi.global.util;

import jakarta.servlet.http.HttpServletResponse;
import lombok.NoArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

import java.time.Duration;
import java.util.List;

@NoArgsConstructor
public class CookieUtil{
    /**
     * httpOnly 쿠키를 만든다. SameSite 는 언제나 Lax 다 — CSRF 토큰 없이 쿠키로 인증하므로 None 으로 바꾸면 다른 사이트의 요청에 쿠키가 실린다.
     * <p>예: buildCookie("accessToken", 토큰, 1시간, true, "") → accessToken=토큰; Secure; HttpOnly; SameSite=Lax
     */
    public static ResponseCookie buildCookie(
            String name,
            String value,
            Duration maxAge,
            boolean secure,
            String domain

    ) {
        ResponseCookie.ResponseCookieBuilder builder = ResponseCookie.from(name, value)
                .httpOnly(true)
            .secure(secure)
                .path("/")
            .sameSite("Lax")
            .maxAge(maxAge);

        if (domain != null && !domain.isBlank()) {
            builder.domain(domain);
        }

        return builder.build();
    }

    /**
     * 로그인 쿠키(accessToken·refreshToken)를 지우는 Set-Cookie 헤더를 응답에 붙인다.
     * <p>예: expireAuthCookies(응답, true, "") → accessToken=; Max-Age=0; Secure …, refreshToken=; Max-Age=0; Secure …
     */
    public static void expireAuthCookies(HttpServletResponse response, boolean secure, String domain) {
        for (String name : List.of("accessToken", "refreshToken")) {
            response.addHeader(HttpHeaders.SET_COOKIE, buildCookie(name, "", Duration.ZERO, secure, domain).toString());
        }
    }
}
