// domain/notification/service/FcmTokenService.java
package com.disaster.alert.alertapi.domain.notification.service;

import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.member.model.Member;
import com.disaster.alert.alertapi.domain.notification.dto.FcmTokenDtos;
import com.disaster.alert.alertapi.domain.notification.model.FcmToken;
import com.disaster.alert.alertapi.domain.notification.repository.FcmTokenRepository;
import com.disaster.alert.alertapi.domain.notification.repository.GuestFcmRegionRepository;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional
public class FcmTokenService {

    private final FcmTokenRepository fcmTokenRepository;
    private final GuestFcmRegionRepository guestFcmRegionRepository;
    private final EntityManager entityManager;

    // 토큰 등록 or 갱신 (UPSERT)
    public void registerToken(Long memberId, FcmTokenDtos.RegisterRequest request) {
        String token = request.token();

        // 이 회원 + 기기의 기존 토큰 행 (있으면 토큰만 갱신할 대상)
        FcmToken deviceRow = fcmTokenRepository
                .findByMemberIdAndDeviceType(memberId, request.deviceType())
                .orElse(null);

        // 동일 토큰이 다른 행(게스트로 먼저 등록됐거나 다른 기기 행)에 있으면
        // 전역 UNIQUE(token) 충돌을 피하기 위해 그 행을 먼저 삭제·flush 한다.
        // (flush 하지 않으면 아래 update/insert 가 먼저 실행돼 순간적으로 토큰이 중복된다.)
        // 게스트 행이었다면 guest_fcm_region 매핑도 함께 지운다 — 안 지우면 그 토큰이
        // 회원용으로 바뀐 뒤에도 게스트 발송 경로(findAllByLegalDistrictCodeIn)에 잡혀 중복 푸시가 된다.
        fcmTokenRepository.findByToken(token)
                .filter(row -> deviceRow == null || !row.getId().equals(deviceRow.getId()))
                .ifPresent(row -> {
                    guestFcmRegionRepository.deleteByFcmToken(token);
                    fcmTokenRepository.delete(row);
                    fcmTokenRepository.flush();
                });

        if (deviceRow != null) {
            deviceRow.updateToken(token);
        } else {
            Member memberRef = entityManager.getReference(Member.class, memberId);
            fcmTokenRepository.save(
                    FcmToken.builder()
                            .member(memberRef)
                            .token(token)
                            .deviceType(request.deviceType())
                            .build()
            );
        }
    }

    // 토큰 삭제 (로그아웃 시) — 존재하면 요청자 본인 소유인지 확인 후 삭제.
    // 이미 없는 토큰은 멱등하게 무시(no-op)한다.
    public void deleteToken(Long memberId, String token) {
        fcmTokenRepository.findByToken(token).ifPresent(existing -> {
            Member owner = existing.getMember();
            if (owner == null || !owner.getId().equals(memberId)) {
                throw new CustomException(ErrorCode.FCM_TOKEN_FORBIDDEN);
            }
            fcmTokenRepository.delete(existing);
        });
    }

    /**
     * 회원의 모든 기기 토큰을 지워 그 회원에게 더는 푸시가 가지 않게 한다.
     * <p>예: 회원 7 의 ANDROID·MOBILE_WEB 토큰 → 둘 다 삭제
     */
    public void deleteAllOf(Long memberId) {
        List<FcmToken> tokens = fcmTokenRepository.findAllByMemberId(memberId);
        // 게스트 지역 발송은 토큰 문자열만 보므로 매핑이 남으면 탈퇴 후에도 푸시가 간다
        tokens.forEach(token -> guestFcmRegionRepository.deleteByFcmToken(token.getToken()));
        fcmTokenRepository.deleteAll(tokens);
    }
}