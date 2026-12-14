package com.disaster.alert.alertapi.global.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@Configuration
@EnableAsync
public class AsyncConfig {

    /**
     * 풀 이름이 없는 @Async(푸시·이메일)가 쓰는 기본 스레드 풀을 만든다.
     * <p>예: 이름 없는 @Async 푸시 7건이 동시에 오면 → 스레드 5개가 바로 처리하고 2건은 대기열에서 기다린다
     *
     * <p>@Primary 가 없으면 Executor 빈이 여럿인 지금 기본 풀을 정하지 못해, 이름 없는 @Async 가
     * SimpleAsyncTaskExecutor 로 조용히 넘어간다. 이 실행기는 작업마다 스레드를 새로 만들어 개수에 제한이 없다.
     */
    @Primary                                                    // 풀 이름이 없는 @Async 가 쓰는 기본 풀로 지정
    @Bean(name = "defaultAsyncExecutor")                        // Spring 이 이 이름으로 풀을 관리
    public Executor defaultAsyncExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor(); // 스레드 풀을 만드는 Spring 클래스
        executor.setCorePoolSize(5);                            // 평소 유지하는 스레드 5개
        executor.setMaxPoolSize(10);                            // 대기열이 가득 찼을 때만 최대 10개까지 늘린다
        executor.setQueueCapacity(100);                         // 스레드가 다 바쁠 때 기다리는 작업 100개까지
        executor.setThreadNamePrefix("async-default-");         // 로그에서 구분하도록 스레드 이름을 async-default-1, -2 … 로 붙인다
        executor.initialize();                                  // 설정대로 풀을 실제로 만든다
        return executor;                                        // 만든 풀을 Spring 빈으로 돌려준다
    }

    /**
     * 번역 전용 스레드 풀을 만든다.
     * <p>예: 번역 120건이 동시에 오면 → 스레드 5개가 처리, 100건 대기, 스레드가 10개까지 늘어 5건 더 처리, 나머지 10건은 거부
     */
    @Bean(name = "translationExecutor")                         // @Async("translationExecutor") 로 지정해서 쓰는 풀
    public Executor translationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor(); // 스레드 풀을 만드는 Spring 클래스
        executor.setCorePoolSize(5);                            // 평소 유지하는 스레드 5개
        executor.setMaxPoolSize(10);                            // 대기열이 가득 찼을 때만 최대 10개까지 늘린다
        executor.setQueueCapacity(100);                         // 스레드가 다 바쁠 때 기다리는 작업 100개까지
        executor.setThreadNamePrefix("translation-");           // 로그에서 구분하도록 스레드 이름을 translation-1, -2 … 로 붙인다
        executor.initialize();                                  // 설정대로 풀을 실제로 만든다
        return executor;                                        // 만든 풀을 Spring 빈으로 돌려준다
    }

    // 클러스터링 일일 검사 전용. 하루 한 번 도는 작업이라 스레드 1개면 충분하고, 번역 풀과 나눠 서로 밀리지 않게 한다.
    @Bean(name = "clusteringCheckExecutor")
    public Executor clusteringCheckExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.setThreadNamePrefix("clustering-check-");
        executor.initialize();
        return executor;
    }

    /**
     * 클러스터링 일일 채점 전용 실행기. 하루치 판정이 순차 LLM 호출 수백 번이라 오래 걸려, 가벼운 일일 검사 풀과 나눠 서로 밀리지 않게 한다.
     * <p>예: 01:00 채점이 길어져도 00:30 검사(clusteringCheckExecutor)는 그대로 돈다. 하루 한 번이라 스레드 1개면 충분하다.
     */
    @Bean(name = "clusteringScoreExecutor")
    public Executor clusteringScoreExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.setThreadNamePrefix("clustering-score-");
        executor.initialize();
        return executor;
    }
}
