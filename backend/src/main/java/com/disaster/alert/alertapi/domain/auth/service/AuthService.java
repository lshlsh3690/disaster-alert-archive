package com.disaster.alert.alertapi.domain.auth.service;

import com.disaster.alert.alertapi.domain.auth.dto.ReissueResponse;
import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.member.dto.*;
import com.disaster.alert.alertapi.domain.member.model.Member;
import com.disaster.alert.alertapi.domain.member.service.MemberDetails;
import com.disaster.alert.alertapi.domain.member.service.MemberService;
import com.disaster.alert.alertapi.global.security.jwt.JwtTokenProvider;
import com.disaster.alert.alertapi.global.service.EmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;


import java.security.SecureRandom;
import java.time.Duration;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuthService {
    private final AuthenticationManager authenticationManager;
    private final MemberService memberService;
    private final JwtTokenProvider jwtTokenProvider;
    private final RefreshTokenService refreshTokenService;
    private final EmailVerificationCodeStore emailVerificationCodeStore;
    private final EmailService emailService;

    @Transactional
    public LoginResponse login(LoginRequest request) {
        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.getEmail(), request.getPassword())
            );

            MemberDetails memberDetails = (MemberDetails) authentication.getPrincipal();
            Member member = memberDetails.member();

            String accessToken = jwtTokenProvider.generateToken(memberDetails.member().getId(), memberDetails.getUsername(), memberDetails.member().getRole().name());
            String refreshToken = jwtTokenProvider.generateRefreshToken(member.getEmail());

            refreshTokenService.save(member.getEmail(), refreshToken, Duration.ofSeconds(jwtTokenProvider.getRefreshTokenExpiration()));

            return LoginResponse.of(member, accessToken, refreshToken);
        } catch (UsernameNotFoundException e){
            throw new CustomException(ErrorCode.MEMBER_NOT_FOUND, "이메일로 회원을 찾을 수 없습니다.");
        } catch (AuthenticationException e) {
            throw new CustomException(ErrorCode.AUTH_INVALID_CREDENTIALS);
        }
    }

    @Transactional
    public ReissueResponse reissue(String refreshToken) {
        if (!jwtTokenProvider.validateToken(refreshToken)) {
            throw new CustomException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        String email = jwtTokenProvider.getClaims(refreshToken).getSubject();
        Member member = memberService.findByEmail(email);

        String newAccessToken = jwtTokenProvider.generateToken(member.getId(), member.getEmail(), member.getRole().name());
        String newRefreshToken = jwtTokenProvider.generateRefreshToken(member.getEmail());

        // 로그아웃했거나 이미 교체된 토큰이면 여기서 거부된다
        if (!refreshTokenService.rotate(email, refreshToken, newRefreshToken,
                Duration.ofSeconds(jwtTokenProvider.getRefreshTokenExpiration()))) {
            throw new CustomException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        return ReissueResponse.of(newAccessToken, newRefreshToken);
    }

    @Transactional
    public void logout(String refreshToken) {
        // 로그아웃은 멱등하게 동작해야 하므로 토큰이 없거나 유효하지 않아도 성공 처리한다.
        if (refreshToken == null || refreshToken.isBlank()) {
            SecurityContextHolder.clearContext();
            return;
        }

        // 토큰이 유효하지 않으면 삭제 없이 그대로 종료
        if (!jwtTokenProvider.validateToken(refreshToken)) {
            SecurityContextHolder.clearContext();
            return;
        }

        String email = jwtTokenProvider.getClaims(refreshToken).getSubject();
        refreshTokenService.delete(email);
        SecurityContextHolder.clearContext();
    }

    public void sendVerificationEmail(String email) {
        if (memberService.existsByEmail(email)) {
            throw new CustomException(ErrorCode.DUPLICATE_EMAIL);
        }
        String code = generateRandomCode();
        emailVerificationCodeStore.save(email, code);
        emailService.send(email, "이메일 인증 코드", "인증 코드는: " + code);
    }

    private String generateRandomCode() {
        try {
            SecureRandom secureRandom = SecureRandom.getInstanceStrong();
            int upperLimit = (int) Math.pow(10, 6);
            int code = secureRandom.nextInt(upperLimit);
            return String.format("%06d", code); // 6자리 코드 생성
        } catch (Exception e) {
            throw new CustomException(ErrorCode.RANDOM_CODE_GENERATION_FAILED, e.getMessage());
        }
    }

    /**
     * 그 이메일을 인증한 요청자만 가입시킨다. 가입이 실패하면 증명값은 남아 다시 시도할 수 있다.
     * <p>예: 남이 인증한 이메일로 증명값 없이 가입 요청 → EMAIL_NOT_VERIFIED
     */
    public MemberDtos.Response signUp(MemberDtos.CreateRequest request, String proof) {
        if (!emailVerificationCodeStore.isVerified(request.getEmail(), proof)) {
            throw new CustomException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        MemberDtos.Response response = memberService.create(request);
        emailVerificationCodeStore.clearVerified(request.getEmail());
        return response;
    }

    /** 코드가 맞으면 가입 때 내야 하는 증명값을 돌려준다. */
    public String verifyEmailCode(String email, String code) {
        if (!emailVerificationCodeStore.consume(email, code)) {
            throw new CustomException(ErrorCode.INVALID_EMAIL_VERIFICATION_CODE);
        }
        return emailVerificationCodeStore.markVerified(email);
    }
}
