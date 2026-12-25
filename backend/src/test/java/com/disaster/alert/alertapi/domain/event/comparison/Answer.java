package com.disaster.alert.alertapi.domain.event.comparison;

/** 판사와 폴백의 답을 한 가지 모양으로 모은 값. 폴백은 "후보를 고름"이 SAME, "NONE"이 DIFF 다. */
public enum Answer { SAME, DIFF, UNSURE, FORMAT_FAILURE }
