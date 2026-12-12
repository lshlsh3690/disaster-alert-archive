package com.disaster.alert.alertapi.domain.disasteralert.constant;

import com.disaster.alert.alertapi.global.config.CacheConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 합성 어노테이션이 비우는 캐시 목록이 {@link StatsCacheNames} 와 어긋나지 않는지 고정한다.
 * 새 통계 캐시를 StatsCacheNames 에 추가하고 어노테이션 목록에 빠뜨리면 여기서 실패한다.
 */
class EvictStatsCachesTest {

    @EvictAllStatsCaches(condition = "#result > 0")
    int withCondition() {
        return 0;
    }

    @EvictAllStatsCaches
    void withoutCondition() {
    }

    @EvictWeatherStatsCaches
    void weatherOnly() {
    }

    @Test
    void 전체_어노테이션은_StatsCacheNames_17개를_모두_비운다() throws Exception {
        CacheEvict evict = mergedEvict("withCondition");

        assertThat(sorted(evict.cacheNames())).isEqualTo(allCacheNames(""));
        assertThat(evict.allEntries()).isTrue();
    }

    @Test
    void 날씨_어노테이션은_WEATHER_로_시작하는_캐시만_비운다() throws Exception {
        CacheEvict evict = mergedEvict("weatherOnly");

        assertThat(sorted(evict.cacheNames())).isEqualTo(allCacheNames("WEATHER_"));
        assertThat(evict.allEntries()).isTrue();
        assertThat(evict.condition()).isEmpty();
    }

    @Test
    void condition_은_CacheEvict_의_condition_으로_넘어간다() throws Exception {
        assertThat(mergedEvict("withCondition").condition()).isEqualTo("#result > 0");
        assertThat(mergedEvict("withoutCondition").condition()).isEmpty();
    }

    @Test
    void 실제_프록시에서_조건이_거짓이면_캐시를_두고_참이면_비운다() {
        new ApplicationContextRunner()
                .withUserConfiguration(CacheConfig.class, CountingConfig.class)
                .run(ctx -> {
                    CountingService service = ctx.getBean(CountingService.class);

                    service.summary();
                    service.evictAll(0);   // 조건 거짓: 캐시 유지
                    service.summary();
                    assertThat(service.callCount()).isEqualTo(1);

                    service.evictAll(1);   // 조건 참: 캐시 삭제
                    service.summary();
                    assertThat(service.callCount()).isEqualTo(2);
                });
    }

    @Configuration
    static class CountingConfig {
        @Bean
        CountingService countingService() {
            return new CountingService();
        }
    }

    static class CountingService {
        private final AtomicInteger calls = new AtomicInteger();

        /** 프록시를 거쳐도 읽히도록 필드가 아니라 메서드로 노출한다. */
        public int callCount() {
            return calls.get();
        }

        @Cacheable(value = StatsCacheNames.SUMMARY, sync = true)
        public String summary() {
            calls.incrementAndGet();
            return "result";
        }

        @EvictAllStatsCaches(condition = "#result > 0")
        public int evictAll(int result) {
            return result;
        }
    }

    private CacheEvict mergedEvict(String methodName) throws Exception {
        Method method = EvictStatsCachesTest.class.getDeclaredMethod(methodName);
        return AnnotatedElementUtils.findMergedAnnotation(method, CacheEvict.class);
    }

    private Set<String> allCacheNames(String fieldPrefix) throws IllegalAccessException {
        Set<String> names = new TreeSet<>();
        for (Field field : StatsCacheNames.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class
                    && field.getName().startsWith(fieldPrefix)) {
                names.add((String) field.get(null));
            }
        }
        return names;
    }

    private Set<String> sorted(String[] names) {
        return new TreeSet<>(Arrays.asList(names));
    }
}
