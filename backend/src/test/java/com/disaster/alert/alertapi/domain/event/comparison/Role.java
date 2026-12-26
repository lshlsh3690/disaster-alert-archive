package com.disaster.alert.alertapi.domain.event.comparison;

/** 비교하는 자리. 폴백을 먼저 고르고, 판사는 그와 다른 모델에서 고른다. */
public enum Role { FALLBACK, JUDGE }
