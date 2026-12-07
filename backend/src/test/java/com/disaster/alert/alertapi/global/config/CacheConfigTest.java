package com.disaster.alert.alertapi.global.config;

import com.disaster.alert.alertapi.domain.disasteralert.constant.StatsCacheNames;
import com.disaster.alert.alertapi.domain.disasteralert.dto.AlertSearchRequest;
import org.junit.jupiter.api.Test;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * /stats 캐시 동작 고정 테스트. 저장소가 Redis든 Caffeine이든 아래 동작은 같아야 한다.
 * Spring 컨텍스트만 띄우고 DB·Redis 는 쓰지 않는다.
 */
class CacheConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(CacheConfig.class, CountingConfig.class);

    @Test
    void 같은_검색조건은_한번만_계산한다() {
        runner.run(ctx -> {
            CountingService service = ctx.getBean(CountingService.class);
            AlertSearchRequest request = AlertSearchRequest.builder().region("서울").type("호우").build();

            service.stats(request);
            service.stats(AlertSearchRequest.builder().region("서울").type("호우").build());

            assertThat(service.callCount()).isEqualTo(1);
        });
    }

    @Test
    void 다른_검색조건은_따로_계산한다() {
        runner.run(ctx -> {
            CountingService service = ctx.getBean(CountingService.class);

            service.stats(AlertSearchRequest.builder().region("서울").build());
            service.stats(AlertSearchRequest.builder().region("부산").build());

            assertThat(service.callCount()).isEqualTo(2);
        });
    }

    @Test
    void evict_하면_다시_계산한다() {
        runner.run(ctx -> {
            CountingService service = ctx.getBean(CountingService.class);
            AlertSearchRequest request = AlertSearchRequest.builder().region("서울").build();

            service.stats(request);
            service.evictAll();
            service.stats(request);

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
        public String stats(AlertSearchRequest request) {
            calls.incrementAndGet();
            return "result";
        }

        @CacheEvict(cacheNames = StatsCacheNames.SUMMARY, allEntries = true)
        public void evictAll() {
        }
    }
}
