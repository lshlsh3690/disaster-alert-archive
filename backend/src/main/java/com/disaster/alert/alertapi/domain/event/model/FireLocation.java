package com.disaster.alert.alertapi.domain.event.model;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class FireLocation {

    /**
     * 문자에서 지역명과 번지 본번을 뽑는다.
     * <p>예: "통진읍 옹정리 325-13 공장 화재" → 옹정리, 325
     */
    private static final Pattern SPOT = Pattern.compile(
            "([가-힣][가-힣0-9]{0,9}?[읍면동리가])\\s*(?:산\\s*)?([0-9]{1,5}+)"
                    + "(?!\\.[0-9]|\\s*(?:시|분|초|층|호|차|명|대|동|일(?![ ]?(?:원|대(?![피응형비책])))|월|년|개|가|건|곳|여|거리|:|km|m|㎞|번(?!지)))");

    /**
     * 지역명처럼 끝나지만 지역명이 아닌 낱말을 거른다.
     * <p>예: "서울방면 3지점" 의 "서울방면" 은 제외
     */
    private static final Pattern NOT_PLACE = Pattern.compile(".*(?:방면|거리|이동|행동|활동|작동|가동|자동|아동|처리|관리|우리|평가|인가|추가)$");

    /**
     * 리·동 앞에 붙여 쓴 읍·면 이름을 떼어낸다.
     * <p>예: "금호읍구암리" → "구암리"
     */
    private static final Pattern EUP_MYEON_WRITTEN_WITHOUT_SPACE = Pattern.compile("^.+[읍면](?=.+[리동가]$)");

    /**
     * 동·리 이름의 구분 번호를 지운다.
     * <p>예: "가좌1동" → "가좌동", "송마1리" → "송마리"
     */
    private static final Pattern DONG_RI_NUMBER = Pattern.compile("[0-9]+(?=[동리]$)");

    private static final Duration SAME_INCIDENT_FOLLOW_UP = Duration.ofHours(1);

    /**
     * 문자에서 뽑은 장소 하나를 담는다. place 는 지역명, mainNumber 는 번지의 본번(하이픈 앞 숫자).
     * <p>예: "옹정리 325-13" → place "옹정리", mainNumber 325
     */
    public record Spot(String place, int mainNumber) {
    }

    /**
     * 문자에 나온 장소를 모두 모은다.
     * <p>예: "옹정리 325-13, 상마리 169 화재" → (옹정리, 325), (상마리, 169)
     */
    public static Set<Spot> spots(String message) {
        if (message == null) {
            return Set.of();
        }
        Set<Spot> spots = new LinkedHashSet<>();                           // 중복 없이, 나온 순서대로 담는다
        Matcher m = SPOT.matcher(message);                                 // 문자에서 SPOT 패턴을 찾을 준비
        while (m.find()) {                                                 // 찾은 곳이 있는 동안 반복
            String place = normalizePlaceName(m.group(1));                 // 지역명(그룹1)을 비교용으로 다듬는다
            if (!NOT_PLACE.matcher(place).matches()) {                     // 지역명이 아닌 낱말은 버린다
                spots.add(new Spot(place, Integer.parseInt(m.group(2))));  // 지역명 + 본번(그룹2)을 담는다
            }
        }
        return spots;
    }

    /**
     * 장소를 따져야 하는 알림인지 본다.
     * <p>예: 유형 "화재", 마지막 문자 2시간 뒤의 "옹정리 325 화재" → true, 30분 뒤면 false
     */
    public static boolean applies(String type, String message, Duration sinceLastAlert) {
        return sinceLastAlert.compareTo(SAME_INCIDENT_FOLLOW_UP) > 0
                && isPointFire(type, message) && !spots(message).isEmpty();
    }

    /**
     * 이벤트에 같은 장소가 하나도 없으면 true. 따질 알림이 아니거나 이벤트의 장소를 모르면 false.
     * <p>예: 새 문자 "상마리 169", 이벤트 "옹정리 325" → true
     */
    public static boolean conflicts(String type, String message, Collection<String> eventMessages,
                                    Duration sinceLastAlert) {
        if (!applies(type, message, sinceLastAlert)) {
            return false;
        }
        Set<Spot> theirs = new LinkedHashSet<>();
        eventMessages.forEach(other -> theirs.addAll(spots(other)));
        return !theirs.isEmpty()
                && spots(message).stream().noneMatch(mine -> theirs.stream().anyMatch(other -> isSameSpot(mine, other)));
    }

    /**
     * 본번이 같고 지역명의 끝부분이 같으면 같은 장소로 본다.
     * <p>예: "인천서구왕길동 64" 와 "왕길동 64" → true
     */
    private static boolean isSameSpot(Spot a, Spot b) {
        return a.mainNumber() == b.mainNumber()
                && (a.place().endsWith(b.place()) || b.place().endsWith(a.place()));
    }

    /**
     * 한 지점의 화재인지 본다.
     * <p>예: 유형 "화재" 또는 본문에 "화재"가 있는 "기타" → true
     */
    private static boolean isPointFire(String type, String message) {
        if ("화재".equals(type)) {
            return true;
        }
        return "기타".equals(type) && message != null && message.contains("화재") && !isAboutWildfire(message);
    }

    /**
     * 산불 이야기인지 본다.
     * <p>예: "산불로 인한 화재" → true
     */
    private static boolean isAboutWildfire(String message) {
        return message.contains("산불");
    }

    /**
     * 문자에 적힌 지역명을 비교용 이름으로 다듬는다.
     * <p>예: "금호읍구암리" → "구암리", "가좌1동" → "가좌동"
     */
    private static String normalizePlaceName(String written) {
        String withoutEupMyeon = EUP_MYEON_WRITTEN_WITHOUT_SPACE.matcher(written).replaceFirst("");
        return DONG_RI_NUMBER.matcher(withoutEupMyeon).replaceFirst("");
    }
}
