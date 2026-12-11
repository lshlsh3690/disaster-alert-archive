package com.disaster.alert.alertapi.domain.member.service;


import com.disaster.alert.alertapi.domain.auth.service.RefreshTokenService;
import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.member.dto.*;
import com.disaster.alert.alertapi.domain.member.model.Member;
import com.disaster.alert.alertapi.domain.member.model.MemberRole;
import com.disaster.alert.alertapi.domain.member.repository.MemberFavoriteRegionRepository;
import com.disaster.alert.alertapi.domain.member.repository.MemberRepository;
import com.disaster.alert.alertapi.domain.member.repository.MemberSocialRepository;
import com.disaster.alert.alertapi.domain.notification.service.FcmTokenService;
import com.disaster.alert.alertapi.domain.openapi.service.OpenApiTokenService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class MemberService {
    private final MemberRepository memberRepository;
    private final MemberSocialRepository memberSocialRepository;
    private final MemberFavoriteRegionRepository memberFavoriteRegionRepository;
    private final PasswordEncoder passwordEncoder;
    private final RefreshTokenService refreshTokenService;
    private final FcmTokenService fcmTokenService;
    private final OpenApiTokenService openApiTokenService;

    @Transactional(readOnly = true)
    public Member findByEmail(String email) {
        return memberRepository.findByEmail(email)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND, "이메일로 회원을 찾을 수 없습니다."));
    }

    @Transactional(readOnly = true)
    public Boolean existsByEmail(String email) {
        return memberRepository.existsByEmail(email);
    }

    public MemberInfoResponse getMemberInfo(Long memberId) {
        return memberRepository.findById(memberId)
                .map(MemberInfoResponse::from)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND, "해당 ID의 회원을 찾을 수 없습니다."));
    }

    @Cacheable(value = "nicknameCheck", key = "#nickname")
    public boolean isNicknameDuplicate(String nickname) {
        boolean existsByNickname = memberRepository.existsByNickname(nickname);
        log.info("Nickname {} exists: {}", nickname, existsByNickname);
        if (existsByNickname){
            throw new CustomException(ErrorCode.DUPLICATE_NICKNAME);
        }
        return false;
    }

    @Transactional
    public MemberDtos.Response create(MemberDtos.CreateRequest req) {
        req.validatePasswordMatch();

        if (memberRepository.existsByEmail(req.getEmail().trim()))
            throw new CustomException(ErrorCode.DUPLICATE_EMAIL, "이미 사용 중인 이메일입니다.");

        Member m = Member.builder()
                .email(req.getEmail().trim())
                .password(passwordEncoder.encode(req.getPassword()))
                .nickname(req.getNickname().trim())
                .role(MemberRole.USER)
                .build();

        return MemberDtos.Response.from(memberRepository.save(m));
    }

    @Transactional
    public MemberResponse updateMember(Long id, MemberUpdateRequest request) {
        Member member = memberRepository.findById(id)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND, "해당 ID의 회원을 찾을 수 없습니다."));

        // 닉네임이 기존과 다르면 중복 검사
        if (!member.getNickname().equals(request.nickname()) &&
                isNicknameDuplicate(request.nickname())) {
            throw new CustomException(ErrorCode.DUPLICATE_NICKNAME);
        }
        member.changeInfo(request.nickname());

        return MemberResponse.from(member);
    }

    /**
     * 회원을 탈퇴시킨다. 개인정보를 익명 값으로 바꾸고 로그인 수단·푸시 대상·서비스키를 없앤다. 글과 댓글은 남는다.
     * <p>예: withdraw(7) → 7 의 이메일로 이메일·소셜 가입을 다시 할 수 있고, 7 의 글은 작성자 닉네임 없이 나온다
     */
    @Transactional
    public void withdraw(Long id) {
        Member member = memberRepository.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND, "해당 ID의 회원을 찾을 수 없습니다."));
        String email = member.getEmail();

        // 정리를 익명화보다 먼저 한다 — member 를 조인하는 조회는 삭제 표시한 회원의 행을 못 찾는다
        memberSocialRepository.deleteByMemberId(id);                    // 같은 소셜 계정으로 로그인하면 새 회원으로 가입된다
        memberFavoriteRegionRepository.deleteAll(memberFavoriteRegionRepository.findByIdMemberId(id));
        fcmTokenService.deleteAllOf(id);
        openApiTokenService.revokeAllOf(id);
        member.withdraw();
        memberRepository.flush();                                       // 다음 줄의 일괄 삭제가 영속성 컨텍스트를 비우므로 위 변경을 먼저 DB 에 쓴다
        refreshTokenService.delete(email);
    }

    /**
     * 탈퇴하지 않은 회원의 닉네임을 id 별로 돌려준다. 탈퇴한 회원은 결과에 없다.
     * <p>예: [1, 2(탈퇴)] → {1=홍길동}
     */
    @Transactional(readOnly = true)
    public Map<Long, String> findNicknames(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return memberRepository.findAllByIdInAndIsDeletedFalse(ids).stream()
                .collect(Collectors.toMap(Member::getId, Member::getNickname));
    }

    private void validateEmailDuplication(String email) {
        if (memberRepository.existsByEmail(email)) {
            throw new CustomException(ErrorCode.DUPLICATE_EMAIL);
        }
    }

    private void validateNicknameDuplication(String nickname) {
        if (memberRepository.existsByNickname(nickname)) {
            throw new CustomException(ErrorCode.DUPLICATE_NICKNAME);
        }
    }
}
