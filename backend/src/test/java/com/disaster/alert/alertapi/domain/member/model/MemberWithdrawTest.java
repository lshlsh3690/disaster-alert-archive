package com.disaster.alert.alertapi.domain.member.model;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

/** 탈퇴한 회원 행에는 개인정보와 로그인 수단이 남지 않는다. */
class MemberWithdrawTest {

    private static final BCryptPasswordEncoder ENCODER = new BCryptPasswordEncoder();

    @Test
    void 탈퇴하면_이메일과_닉네임이_개인정보_없는_값으로_바뀐다() {
        Member member = member(42L, "hong@example.com", "홍길동", "secret123");

        member.withdraw();

        assertThat(member.isDeleted()).isTrue();
        assertThat(member.getEmail()).doesNotContain("hong").endsWith(".invalid");
        assertThat(member.getNickname()).doesNotContain("홍길동").isNotBlank();
    }

    @Test
    void 탈퇴한_회원마다_이메일과_닉네임이_다르고_컬럼_길이_안에_든다() {
        Member first = member(1L, "a@example.com", "같은닉", "pw");
        Member second = member(Long.MAX_VALUE, "b@example.com", "같은닉", "pw");

        first.withdraw();
        second.withdraw();

        assertThat(first.getEmail()).isNotEqualTo(second.getEmail());
        assertThat(first.getNickname()).isNotEqualTo(second.getNickname());
        assertThat(second.getEmail()).hasSizeLessThanOrEqualTo(255);
        assertThat(second.getNickname()).hasSizeLessThanOrEqualTo(255);
    }

    @Test
    void 탈퇴하면_어떤_비밀번호로도_로그인할_수_없다() {
        Member member = member(7L, "c@example.com", "닉", "secret123");

        member.withdraw();

        assertThat(ENCODER.matches("secret123", member.getPassword())).isFalse();
        assertThat(ENCODER.matches("", member.getPassword())).isFalse();
    }

    private static Member member(Long id, String email, String nickname, String rawPassword) {
        return Member.builder()
                .id(id)
                .email(email)
                .password(ENCODER.encode(rawPassword))
                .nickname(nickname)
                .role(MemberRole.USER)
                .build();
    }
}
