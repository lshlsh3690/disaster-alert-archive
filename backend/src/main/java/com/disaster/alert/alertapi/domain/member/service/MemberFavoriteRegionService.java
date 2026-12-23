package com.disaster.alert.alertapi.domain.member.service;

import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.legaldistrict.model.LegalDistrict;
import com.disaster.alert.alertapi.domain.legaldistrict.repository.LegalDistrictRepository;
import com.disaster.alert.alertapi.domain.member.dto.MemberFavoriteRegionDtos;
import com.disaster.alert.alertapi.domain.member.model.MemberFavoriteRegion;
import com.disaster.alert.alertapi.domain.member.repository.MemberFavoriteRegionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class MemberFavoriteRegionService {

    private final MemberFavoriteRegionRepository memberFavoriteRegionRepository;
    private final LegalDistrictRepository legalDistrictRepository;

    @Transactional(readOnly = true)
    public List<MemberFavoriteRegionDtos.Response> getMyFavoriteRegions(Long memberId) {
        return memberFavoriteRegionRepository.findByIdMemberId(memberId)
                .stream()
                .map(MemberFavoriteRegionDtos.Response::from)
                .toList();
    }

    /**
     * 회원의 관심 지역을 추가한다. 등록 개수에는 제한이 없다.
     * <p>예: 이미 10개를 등록한 회원이 새 코드를 추가 → 11번째 관심 지역으로 저장
     */
    @Transactional
    public MemberFavoriteRegionDtos.Response addFavoriteRegion(Long memberId, String legalDistrictCode) {
        LegalDistrict legalDistrict = legalDistrictRepository.findByCode(legalDistrictCode)
                .orElseThrow(() -> new CustomException(ErrorCode.LEGAL_DISTRICT_NOT_FOUND));
        if (memberFavoriteRegionRepository.existsByIdMemberIdAndIdLegalDistrictCode(memberId, legalDistrictCode)) {
            throw new CustomException(ErrorCode.FAVORITE_REGION_ALREADY_EXISTS);
        }
        MemberFavoriteRegion saved = memberFavoriteRegionRepository.save(MemberFavoriteRegion.of(memberId, legalDistrictCode));
        return new MemberFavoriteRegionDtos.Response(legalDistrictCode, legalDistrict.getName(), saved.getCreatedAt());
    }

    @Transactional
    public void deleteFavoriteRegion(Long memberId, String legalDistrictCode) {
        if (!memberFavoriteRegionRepository.existsByIdMemberIdAndIdLegalDistrictCode(memberId, legalDistrictCode)) {
            throw new CustomException(ErrorCode.FAVORITE_REGION_NOT_FOUND);
        }
        memberFavoriteRegionRepository.deleteByIdMemberIdAndIdLegalDistrictCode(memberId, legalDistrictCode);
    }
}