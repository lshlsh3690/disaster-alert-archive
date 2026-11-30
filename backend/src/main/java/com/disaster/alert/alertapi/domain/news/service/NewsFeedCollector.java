package com.disaster.alert.alertapi.domain.news.service;

import com.disaster.alert.alertapi.domain.news.repository.NewsFeedArticleRepository;
import com.disaster.alert.alertapi.domain.news.source.YonhapNewsClient;
import com.disaster.alert.alertapi.domain.news.source.YonhapNewsPage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 연합뉴스를 조금씩 돌아가며 받아 저장한다.
 *
 * <p>출처의 목록은 어떤 항목으로도 정렬돼 있지 않고 새 기사가 중간 쪽에 끼어 들어온다(2026-11-30 전 쪽 확인:
 * 새 기사의 3분의 1이 중간). 그래서 "뒤쪽만 이어 받기"는 기사를 놓친다. 뒤에서 앞으로 전 쪽을 순환한다 —
 * 처음 받을 때 최근 기사가 먼저 들어온다. 한 번에 {@value #PAGES_PER_RUN}쪽만 읽는 것은 스케줄러 스레드가
 * 하나라 오래 잡으면 재난문자 수집이 밀리기 때문이다.
 */
@Service
@RequiredArgsConstructor
public class NewsFeedCollector {

    static final int PAGE_SIZE = 1000;
    static final int PAGES_PER_RUN = 3;

    private final YonhapNewsClient client;
    private final NewsFeedArticleRepository repository;
    private final TransactionTemplate transactionTemplate;

    /** 다음에 읽을 쪽. 0 이면 아직 전체 건수를 모른다. 재시작하면 처음부터 돌아도 덮어쓰기라 해가 없다. */
    private int nextPage;

    public synchronized void collect() {
        for (int read = 0; read < PAGES_PER_RUN; read++) {
            int page = Math.max(1, nextPage);
            YonhapNewsPage result = client.fetch(page, PAGE_SIZE);
            save(result);
            int lastPage = Math.max(1, (result.totalCount() + PAGE_SIZE - 1) / PAGE_SIZE);
            // 처음에는 1쪽에서 전체 건수를 알고 마지막 쪽으로 간다. 1쪽까지 내려오면 다시 마지막 쪽
            nextPage = (nextPage == 0 || page == 1) ? lastPage : page - 1;
        }
    }

    private void save(YonhapNewsPage result) {
        transactionTemplate.executeWithoutResult(tx -> {
            result.articles().forEach(a -> repository.upsert(a.getYnaNo(), a.getTitle(), a.getPublishedAt()));
            if (!result.deletedIds().isEmpty()) {
                repository.deleteAllByIdInBatch(result.deletedIds());
            }
        });
    }
}
