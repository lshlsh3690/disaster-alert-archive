package com.disaster.alert.alertapi.global.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.annotation.Async;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * @Async 가 어느 스레드 풀에서 도는지 고정하는 테스트. Spring 컨텍스트만 띄우고 DB 는 쓰지 않는다.
 */
class AsyncConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(AsyncConfig.class, ProbeConfig.class);

    @Test
    void 이름_없는_Async_는_기본_풀에서_돈다() {
        runner.run(ctx -> {
            String thread = ctx.getBean(Probe.class).bare().get(5, TimeUnit.SECONDS);

            assertThat(thread).startsWith("async-default-");
        });
    }

    @Test
    void 이름을_지정한_Async_는_번역_풀에서_돈다() {
        runner.run(ctx -> {
            String thread = ctx.getBean(Probe.class).translation().get(5, TimeUnit.SECONDS);

            assertThat(thread).startsWith("translation-");
        });
    }

    @Test
    void 풀과_대기열이_가득_차면_다음_작업은_TaskRejectedException_으로_거부된다() {
        runner.run(ctx -> {
            // 일일 검사 풀은 스레드 1개 + 대기열 1개라 세 번째 작업부터 넘친다
            Executor pool = ctx.getBean("clusteringCheckExecutor", Executor.class);
            CountDownLatch release = new CountDownLatch(1);
            Runnable blocking = () -> {
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            };
            try {
                pool.execute(blocking); // 스레드가 잡는다
                pool.execute(blocking); // 대기열에 들어간다

                assertThatThrownBy(() -> pool.execute(blocking)).isInstanceOf(TaskRejectedException.class);
            } finally {
                release.countDown();
            }
        });
    }

    static class Probe {
        @Async
        public CompletableFuture<String> bare() {
            return CompletableFuture.completedFuture(Thread.currentThread().getName());
        }

        @Async("translationExecutor")
        public CompletableFuture<String> translation() {
            return CompletableFuture.completedFuture(Thread.currentThread().getName());
        }
    }

    @Configuration
    static class ProbeConfig {
        @Bean
        Probe probe() {
            return new Probe();
        }
    }
}
