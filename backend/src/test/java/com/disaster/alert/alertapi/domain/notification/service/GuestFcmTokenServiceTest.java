package com.disaster.alert.alertapi.domain.notification.service;

import com.disaster.alert.alertapi.domain.notification.dto.FcmTokenDtos;
import com.disaster.alert.alertapi.domain.notification.model.FcmToken;
import com.disaster.alert.alertapi.domain.notification.model.GuestFcmRegion;
import com.disaster.alert.alertapi.domain.notification.repository.FcmTokenRepository;
import com.disaster.alert.alertapi.domain.notification.repository.GuestFcmRegionRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link GuestFcmTokenService#registerGuestToken} 순수 단위 테스트.
 * 게스트 관심 지역은 개수 제한 없이 등록할 수 있는지 확인한다.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("GuestFcmTokenService 게스트 관심 지역 등록")
class GuestFcmTokenServiceTest {

    @Mock
    private FcmTokenRepository fcmTokenRepository;

    @Mock
    private GuestFcmRegionRepository guestFcmRegionRepository;

    @Mock
    private EntityManager entityManager;

    @InjectMocks
    private GuestFcmTokenService guestFcmTokenService;

    @Test
    @DisplayName("게스트가 관심 지역을 예전 한도(5개)보다 많은 7개 보내도 모두 저장한다 — 개수 제한이 없다")
    void registersMoreThanFiveRegions() {
        List<String> codes = IntStream.rangeClosed(1, 7)
                .mapToObj(i -> String.format("11%03d00000", i))
                .toList();
        when(fcmTokenRepository.findByToken("guest-token")).thenReturn(Optional.empty());

        guestFcmTokenService.registerGuestToken(
                new FcmTokenDtos.GuestRegisterRequest("guest-token", "MOBILE_WEB", codes));

        verify(fcmTokenRepository).save(org.mockito.ArgumentMatchers.any(FcmToken.class));
        verify(guestFcmRegionRepository).deleteByFcmToken("guest-token");
        ArgumentCaptor<GuestFcmRegion> captor = ArgumentCaptor.forClass(GuestFcmRegion.class);
        verify(guestFcmRegionRepository, org.mockito.Mockito.times(7)).save(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(GuestFcmRegion::getLegalDistrictCode)
                .containsExactlyElementsOf(codes);
    }
}
