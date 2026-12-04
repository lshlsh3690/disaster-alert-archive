package com.disaster.alert.alertapi.domain.event.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FireLocationTest {

    private static final Duration LATER = Duration.ofDays(1);

    private static boolean conflicts(String message, String... event) {
        return FireLocation.conflicts("화재", message, List.of(event), LATER);
    }

    @Test
    @DisplayName("동과 번지를 뽑고 부번은 버린다")
    void extractsDongAndMainNumber() {
        assertThat(FireLocation.spots("통진읍 옹정리 325-13 인근 화재")).containsExactly(new FireLocation.Spot("옹정리", 325));
        assertThat(FireLocation.spots("마도면 슬항리 산 30-2번지 화재")).containsExactly(new FireLocation.Spot("슬항리", 30));
        assertThat(FireLocation.spots("강동동29-369(장소 정정)인근 화재")).containsExactly(new FireLocation.Spot("강동동", 29));
    }

    @Test
    @DisplayName("붙여 쓴 읍·면과 번호 붙은 행정동은 같은 이름으로 본다")
    void normalizesDongNames() {
        assertThat(FireLocation.spots("금호읍구암리 1331-1 위험물 폭발")).containsExactly(new FireLocation.Spot("구암리", 1331));
        assertThat(FireLocation.spots("가좌1동 591-5 공장 화재")).containsExactly(new FireLocation.Spot("가좌동", 591));
    }

    @Test
    @DisplayName("시각·층·동호수·방면 차로는 번지가 아니다")
    void ignoresNonAddressNumbers() {
        assertThat(FireLocation.spots("서울방면 2차로에서 화재 발생")).isEmpty();
        assertThat(FireLocation.spots("행복아파트 103동 5층 화재")).isEmpty();
        assertThat(FireLocation.spots("가좌동 13시 22분경 화재")).isEmpty();
        assertThat(FireLocation.spots("월곶삼거리 2km 구간 화재")).isEmpty();
    }

    @Test
    @DisplayName("동이 다르거나 번지가 다르면 어긋난다")
    void conflictsWhenDongOrNumberDiffers() {
        assertThat(conflicts("대곶면 상마리 169번지 공장 화재", "통진읍 옹정리 325-13 인근 화재")).isTrue();
        assertThat(conflicts("계수동 126-1번지 공장 화재", "계수동 396번지 공장 화재")).isTrue();
    }

    @Test
    @DisplayName("이벤트의 장소 중 하나라도 맞으면 어긋나지 않는다")
    void matchesAnySpot() {
        assertThat(conflicts("구암리 1331-1 폭발, 대피장소 교대리 130-3",
                "구암리 1331-1번지 폭발사고")).isFalse();
        assertThat(conflicts("옹정리 325 화재 진화", "상마리 169 화재", "옹정리 325-13 화재")).isFalse();
    }

    @Test
    @DisplayName("어느 한쪽에 장소가 없으면 어긋나지 않는다")
    void noConflictWithoutSpot() {
        assertThat(conflicts("화재가 완진되었습니다", "옹정리 325 화재")).isFalse();
        assertThat(conflicts("옹정리 325 화재", "화재가 발생했습니다")).isFalse();
    }

    @Test
    @DisplayName("화재 유형과 본문이 화재인 기타에만 적용한다")
    void appliesOnlyToFire() {
        List<String> event = List.of("옹정리 325 화재");
        assertThat(FireLocation.conflicts("기타", "상마리 169 화재", event, LATER)).isTrue();
        assertThat(FireLocation.conflicts("기타", "상마리 169 단수", event, LATER)).isFalse();
        assertThat(FireLocation.conflicts("기타", "상마리 169 산불로 인한 화재", event, LATER)).isFalse();
        assertThat(FireLocation.conflicts("수도", "상마리 169 화재", event, LATER)).isFalse();
    }

    @Test
    @DisplayName("N가 법정동은 가까지 이름이고 그 뒤가 번지다")
    void keepsNumberedGaDistrict() {
        assertThat(conflicts("문래동3가 54-1 공장 화재", "문래동3가 100 상가 화재")).isTrue();
        assertThat(conflicts("문래동3가 54 화재 진화", "문래동3가 54-1 공장 화재")).isFalse();
    }

    @Test
    @DisplayName("거리·소수 km·곳·국도 번호·인원 수는 번지가 아니다")
    void ignoresCountsAndRoadNumbers() {
        assertThat(FireLocation.spots("통진읍 4거리 인근 화재")).isEmpty();
        assertThat(FireLocation.spots("옹정리 1.5km 지점 화재")).isEmpty();
        assertThat(FireLocation.spots("공장 화재가 2곳에서 발생")).isEmpty();
        assertThat(FireLocation.spots("옹정리 12번 국도 화재")).isEmpty();
        assertThat(FireLocation.spots("출동 20여대 화재 진화")).isEmpty();
    }

    @Test
    @DisplayName("알려진 한계: 한 화재를 기관마다 다른 번지로 알리면 갈라진다")
    void splitsSameFireReportedWithDifferentNumbers() {
        assertThat(conflicts("숭의동 301-6 사우나 화재", "숭의동 294-11 사우나 화재")).isTrue();
    }

    @Test
    @DisplayName("번지 뒤의 일원·일대·일 원은 날짜가 아니다")
    void keepsNumberFollowedByAreaWord() {
        assertThat(FireLocation.spots("은현면 하패리 967일원 공장 화재")).containsExactly(new FireLocation.Spot("하패리", 967));
        assertThat(FireLocation.spots("삼숭동 635 일대 화재")).containsExactly(new FireLocation.Spot("삼숭동", 635));
        assertThat(FireLocation.spots("가좌동 13일 화재 발생")).isEmpty();
    }

    @Test
    @DisplayName("시·구를 붙여 쓴 지역명은 동 이름만 쓴 것과 같은 장소다")
    void matchesPlaceWrittenGluedToCityName() {
        assertThat(conflicts("인천서구왕길동 64-53 공장 화재", "왕길동 64-53 공장화재")).isFalse();
        assertThat(conflicts("인천서구왕길동 64-53 공장 화재", "왕길동 99 공장화재")).isTrue();
    }

    @Test
    @DisplayName("마지막 알림에서 1시간 이내면 번지가 달라도 갈라놓지 않는다")
    void doesNotApplyWithinAnHour() {
        List<String> event = List.of("행정리 40-1 차량화재");
        String next = "행정리 49-11 차량 화재";
        assertThat(FireLocation.conflicts("화재", next, event, Duration.ofMinutes(60))).isFalse();
        assertThat(FireLocation.conflicts("화재", next, event, Duration.ofMinutes(61))).isTrue();
    }

    @Test
    @DisplayName("번호 붙은 리는 번호 없는 리와 같은 이름이다")
    void normalizesNumberedRi() {
        assertThat(conflicts("송마리 50 화재 완진", "대곶면 송마1리 50 창고 화재")).isFalse();
    }

    @Test
    @DisplayName("날짜 뒤의 대피·대응은 일대가 아니다")
    void dateFollowedByEvacuationIsNotAnAddress() {
        assertThat(FireLocation.spots("가좌동 13일 대응1단계 발령")).isEmpty();
        assertThat(FireLocation.spots("가좌동 13일 대피 안내")).isEmpty();
    }

    @Test
    @DisplayName("번지 뒤에 띄어 쓴 낱말은 단위 글자로 시작해도 번지를 버리지 않는다")
    void keepsNumberFollowedBySeparateWord() {
        for (String word : List.of("대형 공장", "대피", "건물", "가구공장", "시장", "여관", "동물병원")) {
            assertThat(FireLocation.spots("상마리 169 " + word + " 화재"))
                    .as(word).containsExactly(new FireLocation.Spot("상마리", 169));
        }
        assertThat(FireLocation.spots("출동 20대 화재 진압")).isEmpty();
    }
}
