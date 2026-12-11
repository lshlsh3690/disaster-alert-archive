package com.disaster.alert.alertapi.domain.member.service;

import com.disaster.alert.alertapi.domain.auth.service.AuthService;
import com.disaster.alert.alertapi.domain.auth.service.EmailVerificationCodeStore;
import com.disaster.alert.alertapi.domain.auth.service.RefreshTokenService;
import com.disaster.alert.alertapi.domain.community.dto.CommunityDtos;
import com.disaster.alert.alertapi.domain.community.model.CommunityPostCategory;
import com.disaster.alert.alertapi.domain.community.service.CommunityService;
import com.disaster.alert.alertapi.domain.member.dto.MemberDtos;
import com.disaster.alert.alertapi.domain.member.model.Member;
import com.disaster.alert.alertapi.domain.member.model.MemberFavoriteRegion;
import com.disaster.alert.alertapi.domain.member.model.MemberRole;
import com.disaster.alert.alertapi.domain.member.model.MemberSocial;
import com.disaster.alert.alertapi.domain.member.repository.MemberFavoriteRegionRepository;
import com.disaster.alert.alertapi.domain.member.repository.MemberRepository;
import com.disaster.alert.alertapi.domain.member.repository.MemberSocialRepository;
import com.disaster.alert.alertapi.domain.notification.dto.FcmTokenDtos;
import com.disaster.alert.alertapi.domain.openapi.dto.OpenApiTokenDtos;
import com.disaster.alert.alertapi.domain.openapi.service.OpenApiTokenService;
import com.disaster.alert.alertapi.domain.notification.model.GuestFcmRegion;
import com.disaster.alert.alertapi.domain.notification.repository.GuestFcmRegionRepository;
import com.disaster.alert.alertapi.domain.notification.service.FcmTokenService;
import com.disaster.alert.alertapi.global.testsupport.IntegrationTest;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** 회원 탈퇴(익명화)의 DB 결과. 각 테스트는 롤백된다. */
@IntegrationTest
@Transactional
class MemberWithdrawalIntegrationTest {

    private static final String EMAIL = "withdraw-it@example.com";
    private static final String REGION_CODE = "1168010100";

    @Autowired private MemberService memberService;
    @Autowired private MemberRepository memberRepository;
    @Autowired private MemberSocialRepository memberSocialRepository;
    @Autowired private MemberFavoriteRegionRepository favoriteRegionRepository;
    @Autowired private RefreshTokenService refreshTokenService;
    @Autowired private FcmTokenService fcmTokenService;
    @Autowired private CommunityService communityService;
    @Autowired private AuthService authService;
    @Autowired private EmailVerificationCodeStore emailVerificationCodeStore;
    @Autowired private EntityManager entityManager;
    @Autowired private OpenApiTokenService openApiTokenService;
    @Autowired private GuestFcmRegionRepository guestFcmRegionRepository;

    private Member member;

    @BeforeEach
    void setUp() {
        member = memberRepository.save(Member.create(EMAIL, "encoded", "탈퇴할사람", MemberRole.USER));
        refreshTokenService.save(EMAIL, "refresh", Duration.ofDays(7));
        fcmTokenService.registerToken(member.getId(), new FcmTokenDtos.RegisterRequest("withdraw-it-token", "ANDROID"));
        memberSocialRepository.save(MemberSocial.builder()
                .member(member).provider("google").providerUserId("withdraw-it-sub").emailFromProvider(EMAIL).build());
        favoriteRegionRepository.save(MemberFavoriteRegion.of(member.getId(), REGION_CODE));
        openApiTokenService.create(member.getId(), new OpenApiTokenDtos.CreateRequest("withdraw-it", null));
        // 회원 토큰으로 게스트 등록 API 를 부르면 같은 토큰의 지역 매핑이 생긴다
        guestFcmRegionRepository.save(GuestFcmRegion.builder().fcmToken("withdraw-it-token").legalDistrictCode(REGION_CODE).build());
        entityManager.flush();
    }

    private long rows(String table, String condition) {
        return ((Number) entityManager
                .createNativeQuery("select count(*) from " + table + " where member_id = :id" + condition)
                .setParameter("id", member.getId())
                .getSingleResult()).longValue();
    }

    @Test
    void 탈퇴하면_로그인_수단과_푸시_대상이_모두_사라진다() {
        memberService.withdraw(member.getId());
        entityManager.flush();
        entityManager.clear();

        assertThat(memberRepository.findByEmail(EMAIL)).isEmpty();
        assertThat(refreshTokenService.rotate(EMAIL, "refresh", "next", Duration.ofDays(7))).isFalse();
        // 리포지토리 조회는 탈퇴 회원을 조인에서 걸러 남은 행도 안 보이므로 SQL 로 센다
        assertThat(rows("fcm_token", "")).isZero();
        assertThat(guestFcmRegionRepository.findAll()).noneMatch(r -> r.getFcmToken().equals("withdraw-it-token"));
        assertThat(rows("member_social", "")).isZero();
        assertThat(rows("member_favorite_region", "")).isZero();
        assertThat(rows("open_api_token", " and revoked_at is null")).isZero();
        assertThat(memberService.findNicknames(List.of(member.getId()))).isEmpty();
    }

    @Test
    void 탈퇴한_이메일로_다시_가입할_수_있다() {
        memberService.withdraw(member.getId());
        entityManager.flush();

        emailVerificationCodeStore.save(EMAIL, "123456");
        String proof = authService.verifyEmailCode(EMAIL, "123456");
        MemberDtos.Response again = authService.signUp(MemberDtos.CreateRequest.builder()
                .email(EMAIL).password("again1234!").confirmPassword("again1234!").nickname("탈퇴할사람").build(), proof);
        entityManager.flush();

        assertThat(again.getId()).isNotEqualTo(member.getId());
        assertThat(again.getEmail()).isEqualTo(EMAIL);
    }

    @Test
    void 탈퇴한_회원의_글은_남고_작성자는_익명으로_나온다() {
        Long postId = communityService.create(member.getId(), MemberRole.USER,
                new CommunityDtos.CreateRequest(CommunityPostCategory.FREE, "제목", "내용")).getId();
        memberService.withdraw(member.getId());
        entityManager.flush();
        entityManager.clear();

        CommunityDtos.Response post = communityService
                .list(CommunityPostCategory.FREE, PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "id")))
                .getContent().get(0);

        assertThat(post.getId()).isEqualTo(postId);
        assertThat(post.getAuthorNickname()).isNull();
    }
}
