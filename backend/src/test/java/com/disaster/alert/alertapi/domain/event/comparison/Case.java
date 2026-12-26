package com.disaster.alert.alertapi.domain.event.comparison;

/**
 * 모델에게 한 번 물을 문제.
 *
 * @param id       "알림a-알림b"
 * @param label    사람 라벨(SAME 또는 DIFF)
 * @param decisive 탈락 판단에 쓰는 문제인지. 폴백은 운영이 실제로 묻는 거리 구간의 쌍만 true
 * @param prompt   운영 코드가 만드는 프롬프트 그대로
 */
public record Case(String id, Answer label, boolean decisive, String prompt) {
}
