package com.disaster.alert.alertapi.domain.disasteralert.constant;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.core.annotation.AliasFor;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * /stats 집계 캐시 17개를 전부 비우는 어노테이션. 새 통계 캐시를 만들면 여기 목록에도 넣는다.
 * <p>예: {@code @EvictAllStatsCaches(condition = "!#result.savedIds().isEmpty()")} → 저장된 알림이 있을 때만 17개를 모두 비운다
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@CacheEvict(cacheNames = {
        StatsCacheNames.SUMMARY, StatsCacheNames.SIDO,                                       // 요약, 시도별
        StatsCacheNames.SIGUNGU, StatsCacheNames.SIGUNGU_BREAKDOWN,                          // 시군구별, 시군구 세부 내역
        StatsCacheNames.REGION_CODE,                                                         // 지역 코드별
        StatsCacheNames.DAILY, StatsCacheNames.HOURLY,                                       // 일별, 시간별
        StatsCacheNames.MONTHLY_TYPE, StatsCacheNames.DAILY_TYPE,                            // 월별 유형, 일별 유형
        StatsCacheNames.WEATHER_CORRELATION, StatsCacheNames.WEATHER_BY_TYPE,                // 날씨 상관(일 단위): 전체, 유형별
        StatsCacheNames.WEATHER_BY_SIDO, StatsCacheNames.WEATHER_BY_SIGUNGU,                 // 날씨 상관(일 단위): 시도별, 시군구별
        StatsCacheNames.WEATHER_HOURLY_CORRELATION, StatsCacheNames.WEATHER_HOURLY_BY_TYPE,  // 날씨 상관(시간 단위): 전체, 유형별
        StatsCacheNames.WEATHER_HOURLY_BY_SIDO, StatsCacheNames.WEATHER_HOURLY_BY_SIGUNGU    // 날씨 상관(시간 단위): 시도별, 시군구별
}, allEntries = true)                                                                        // 각 캐시의 항목을 전부 지운다
public @interface EvictAllStatsCaches {

    /** 비우는 조건(SpEL). 비워 두면 항상 비운다. */
    @AliasFor(annotation = CacheEvict.class, attribute = "condition")
    String condition() default "";
}
