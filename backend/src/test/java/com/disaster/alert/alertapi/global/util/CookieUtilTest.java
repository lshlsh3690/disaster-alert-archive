package com.disaster.alert.alertapi.global.util;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.ResponseCookie;

import java.time.Duration;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/** 인증 쿠키는 운영(https)에서만 Secure 이고, SameSite 는 언제나 Lax 다(CSRF 토큰 없이 쿠키로 인증하므로). */
class CookieUtilTest {

    @Test
    void Secure_쿠키도_SameSite_는_Lax_다() {
        ResponseCookie cookie = CookieUtil.buildCookie("accessToken", "v", Duration.ofHours(1), true, "");

        assertThat(cookie.isSecure()).isTrue();
        assertThat(cookie.getSameSite()).isEqualTo("Lax");
    }

    @Test
    void 로컬_http_쿠키는_Secure_가_아니고_Lax_다() {
        ResponseCookie cookie = CookieUtil.buildCookie("accessToken", "v", Duration.ofHours(1), false, "");

        assertThat(cookie.isSecure()).isFalse();
        assertThat(cookie.getSameSite()).isEqualTo("Lax");
    }

    @Test
    void 운영_프로필만_Secure_쿠키를_켠다() {
        assertThat(yaml("application-prod.yml").getProperty("cookie.secure")).isEqualTo("true");
        assertThat(yaml("application.yml").getProperty("cookie.secure")).isEqualTo("false");
    }

    private static Properties yaml(String path) {
        YamlPropertiesFactoryBean factory = new YamlPropertiesFactoryBean();
        factory.setResources(new ClassPathResource(path));
        return factory.getObject();
    }
}
