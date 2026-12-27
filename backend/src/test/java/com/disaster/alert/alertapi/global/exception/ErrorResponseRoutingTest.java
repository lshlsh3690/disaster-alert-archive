package com.disaster.alert.alertapi.global.exception;

import com.disaster.alert.alertapi.domain.auth.controller.AuthController;
import com.disaster.alert.alertapi.domain.auth.service.AuthService;
import com.disaster.alert.alertapi.domain.member.model.Member;
import com.disaster.alert.alertapi.domain.member.model.MemberRole;
import com.disaster.alert.alertapi.domain.member.service.CustomUserDetailsService;
import com.disaster.alert.alertapi.domain.member.service.MemberDetails;
import com.disaster.alert.alertapi.domain.useralert.controller.UserDisasterAlertController;
import com.disaster.alert.alertapi.domain.useralert.service.UserDisasterAlertService;
import com.disaster.alert.alertapi.domain.openapi.service.OpenApiTokenService;
import com.disaster.alert.alertapi.global.config.SecurityConfig;
import com.disaster.alert.alertapi.global.security.jwt.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.mapping.JpaMetamodelMappingContext;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 운영에서 500 이 난 요청을 실제 보안 설정과 MVC 라우팅으로 보낸다. DB 는 쓰지 않는다.
@WebMvcTest(controllers = {UserDisasterAlertController.class, AuthController.class})
@Import(SecurityConfig.class)
class ErrorResponseRoutingTest {

    @Autowired
    MockMvc mockMvc;
    @MockitoBean
    UserDisasterAlertService userDisasterAlertService;
    @MockitoBean
    AuthService authService;
    @MockitoBean
    CustomUserDetailsService customUserDetailsService;
    @MockitoBean
    JwtTokenProvider jwtTokenProvider;
    @MockitoBean
    OpenApiTokenService openApiTokenService;
    @MockitoBean
    BCryptPasswordEncoder passwordEncoder;
    @MockitoBean
    JpaMetamodelMappingContext jpaMetamodelMappingContext;

    @Test
    void 없는_주소는_404다() throws Exception {
        // GET /api/v1/alerts -> 404
        mockMvc.perform(get("/api/v1/alerts")).andExpect(status().isNotFound());
    }

    @Test
    void POST_전용_주소를_GET하면_405다() throws Exception {
        // GET /api/v1/auth/login -> 405
        mockMvc.perform(get("/api/v1/auth/login")).andExpect(status().isMethodNotAllowed());
    }

    @Test
    void 로그인_주소에_JSON이_아닌_본문을_보내면_415다() throws Exception {
        // POST /api/v1/auth/login (text/plain) -> 415
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.TEXT_PLAIN).content("a"))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void 비로그인도_제보_목록을_본다() throws Exception {
        // 작성자 조건 없이(null) 조회한다
        when(userDisasterAlertService.list(any(), isNull())).thenReturn(Page.empty());

        // GET /api/v1/user-alerts (쿠키 없음) -> 200
        mockMvc.perform(get("/api/v1/user-alerts")).andExpect(status().isOk());
        verify(userDisasterAlertService).list(any(), isNull());
    }

    @Test
    void 로그인하면_내_제보를_회원_id로_조회한다() throws Exception {
        Member member = Member.builder().id(7L).email("a@b.c").password("x").role(MemberRole.USER).build();
        when(userDisasterAlertService.list(any(), eq(7L))).thenReturn(Page.empty());

        // GET /api/v1/user-alerts?mine=true (7번 회원) -> 작성자 7 로 조회
        mockMvc.perform(get("/api/v1/user-alerts").param("mine", "true").with(user(new MemberDetails(member))))
                .andExpect(status().isOk());
        verify(userDisasterAlertService).list(any(), eq(7L));
    }

    @Test
    void 비로그인이_내_제보를_요청하면_401이다() throws Exception {
        // GET /api/v1/user-alerts?mine=true (쿠키 없음) -> 401
        mockMvc.perform(get("/api/v1/user-alerts").param("mine", "true")).andExpect(status().isUnauthorized());
    }
}
