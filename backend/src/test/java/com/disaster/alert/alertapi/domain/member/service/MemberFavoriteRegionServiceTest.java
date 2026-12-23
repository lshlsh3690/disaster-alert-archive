package com.disaster.alert.alertapi.domain.member.service;

import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.legaldistrict.model.LegalDistrict;
import com.disaster.alert.alertapi.domain.legaldistrict.repository.LegalDistrictRepository;
import com.disaster.alert.alertapi.domain.member.dto.MemberFavoriteRegionDtos;
import com.disaster.alert.alertapi.domain.member.model.MemberFavoriteRegion;
import com.disaster.alert.alertapi.domain.member.repository.MemberFavoriteRegionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link MemberFavoriteRegionService#addFavoriteRegion} 순수 단위 테스트.
 * 관심 지역은 개수 제한 없이 등록할 수 있고, 중복·없는 코드 거절은 그대로인지 확인한다.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("MemberFavoriteRegionService 관심 지역 추가")
class MemberFavoriteRegionServiceTest {

    private static final Long MEMBER_ID = 1L;
    private static final String CODE = "1168000000";

    @Mock
    private MemberFavoriteRegionRepository memberFavoriteRegionRepository;

    @Mock
    private LegalDistrictRepository legalDistrictRepository;

    @InjectMocks
    private MemberFavoriteRegionService memberFavoriteRegionService;

    private LegalDistrict district(String code) {
        return LegalDistrict.builder().code(code).name("서울특별시 강남구").build();
    }

    @Test
    @DisplayName("이미 관심 지역을 여러 개(예: 10개 이상) 등록한 회원도 새 지역을 추가할 수 있다 — 개수 제한이 없다")
    void addsRegionRegardlessOfCurrentCount() {
        when(legalDistrictRepository.findByCode(CODE)).thenReturn(Optional.of(district(CODE)));
        when(memberFavoriteRegionRepository.existsByIdMemberIdAndIdLegalDistrictCode(MEMBER_ID, CODE)).thenReturn(false);
        when(memberFavoriteRegionRepository.save(any(MemberFavoriteRegion.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        MemberFavoriteRegionDtos.Response response = memberFavoriteRegionService.addFavoriteRegion(MEMBER_ID, CODE);

        assertThat(response.getLegalDistrictCode()).isEqualTo(CODE);
        verify(memberFavoriteRegionRepository).save(any(MemberFavoriteRegion.class));
        verify(memberFavoriteRegionRepository, never()).countByIdMemberId(MEMBER_ID);
    }

    @Test
    @DisplayName("이미 등록한 지역을 다시 추가하면 FAVORITE_REGION_ALREADY_EXISTS 로 거절한다")
    void rejectsDuplicateRegion() {
        when(legalDistrictRepository.findByCode(CODE)).thenReturn(Optional.of(district(CODE)));
        when(memberFavoriteRegionRepository.existsByIdMemberIdAndIdLegalDistrictCode(MEMBER_ID, CODE)).thenReturn(true);

        assertThatThrownBy(() -> memberFavoriteRegionService.addFavoriteRegion(MEMBER_ID, CODE))
                .isInstanceOf(CustomException.class)
                .extracting(e -> ((CustomException) e).getErrorCode())
                .isEqualTo(ErrorCode.FAVORITE_REGION_ALREADY_EXISTS);
        verify(memberFavoriteRegionRepository, never()).save(any());
    }

    @Test
    @DisplayName("존재하지 않는 법정동 코드는 LEGAL_DISTRICT_NOT_FOUND 로 거절한다")
    void rejectsUnknownDistrictCode() {
        when(legalDistrictRepository.findByCode("0000000000")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> memberFavoriteRegionService.addFavoriteRegion(MEMBER_ID, "0000000000"))
                .isInstanceOf(CustomException.class)
                .extracting(e -> ((CustomException) e).getErrorCode())
                .isEqualTo(ErrorCode.LEGAL_DISTRICT_NOT_FOUND);
        verify(memberFavoriteRegionRepository, never()).save(any());
    }
}
