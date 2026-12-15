package com.disaster.alert.alertapi.domain.event.model;

/**
 * 알림이 어떤 방식으로 이벤트에 합류했는지 표식 (disaster_alert.event_merge_method).
 *
 * <p>감사·튜닝용이다. 코사인 유사도는 임베딩으로 다시 계산할 수 있지만 LLM 판정은 일회성이라 다시 만들 수 없어,
 * 가장 위험한 {@link #LLM}·{@link #LLM_FALLBACK} 병합을 나중에 검수하고 되돌리려고 남긴다.
 */
public enum MergeMethod {
    SEED,           // 이벤트 첫 알림, 비교 대상 없음 (예: sequence_no=1)
    EMBEDDING,      // 같은 지역 + 임베딩 거리가 병합 기준 이하라 병합 (예: 거리 0.15 <= 0.191)
    BROADCAST,      // 광역 알림을 시도+유형 또는 전국 키로 병합, 임베딩 안 씀 (예: 전국 한파 안내)
    IDENTITY,       // 실종 인물 신원(이름+나이+키) 일치로 병합, LLM 안 씀 (예: "김OO 70세" 재신고)
    LLM,            // 동물 탈출·출몰을 LLM 이 같은 개체로 판정해 병합 (예: 대전 탈출 늑대 -> 청주 유입 확인 문자)
    LLM_FALLBACK,   // 같은 지역 사고성 사건이 거리가 기준을 살짝 넘어 LLM 판정으로 병합 (예: 같은 붕괴 사고의 다른 안내)
    GLOBAL_TYPE,    // 전국 통합 유형을 시간 윈도우(7일)로만 하나의 광역 이벤트에 병합 (예: 태풍)
    REGIONAL_TYPE,  // 지역 한정 유형을 같은 시군구·유형·윈도우로 병합, 임베딩·LLM 안 씀 (예: 같은 시군구 산불)
    NATIONAL_EVENT  // 전국 예정 행사를 같은 행사 제목의 전국 이벤트(마지막 알림 후 72시간 안)에 병합 (예: 수능)
}
