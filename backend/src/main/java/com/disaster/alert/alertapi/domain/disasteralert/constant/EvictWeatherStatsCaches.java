package com.disaster.alert.alertapi.domain.disasteralert.constant;

import org.springframework.cache.annotation.CacheEvict;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * /stats 의 날씨 상관 캐시 8개만 비우는 어노테이션. 날씨 데이터를 갱신하는 스케줄러가 쓴다.
 * <p>예: {@code @EvictWeatherStatsCaches} → 날씨 상관 캐시만 비우고 요약·시도별 같은 알림 통계 캐시는 둔다
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@CacheEvict(cacheNames = {
        StatsCacheNames.WEATHER_CORRELATION, StatsCacheNames.WEATHER_BY_TYPE,                // 날씨 상관(일 단위): 전체, 유형별
        StatsCacheNames.WEATHER_BY_SIDO, StatsCacheNames.WEATHER_BY_SIGUNGU,                 // 날씨 상관(일 단위): 시도별, 시군구별
        StatsCacheNames.WEATHER_HOURLY_CORRELATION, StatsCacheNames.WEATHER_HOURLY_BY_TYPE,  // 날씨 상관(시간 단위): 전체, 유형별
        StatsCacheNames.WEATHER_HOURLY_BY_SIDO, StatsCacheNames.WEATHER_HOURLY_BY_SIGUNGU    // 날씨 상관(시간 단위): 시도별, 시군구별
}, allEntries = true)                                                                        // 각 캐시의 항목을 전부 지운다
public @interface EvictWeatherStatsCaches {
}
