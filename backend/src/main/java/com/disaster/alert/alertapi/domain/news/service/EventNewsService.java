package com.disaster.alert.alertapi.domain.news.service;

import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.disasteralert.dto.AlertSnLookup;
import com.disaster.alert.alertapi.domain.disasteralert.service.DisasterAlertQueryService;
import com.disaster.alert.alertapi.domain.event.dto.EventNewsSubject;
import com.disaster.alert.alertapi.domain.event.model.MissingPersonIdentity;
import com.disaster.alert.alertapi.domain.event.service.EventQueryService;
import com.disaster.alert.alertapi.domain.news.config.NewsProperties;
import com.disaster.alert.alertapi.domain.news.dto.EventNewsResponse;
import com.disaster.alert.alertapi.domain.news.dto.EventNewsResponse.Status;
import com.disaster.alert.alertapi.domain.news.model.EventNewsArticle;
import com.disaster.alert.alertapi.domain.news.model.EventNewsSearch;
import com.disaster.alert.alertapi.domain.news.model.NewsItem;
import com.disaster.alert.alertapi.domain.news.model.NewsPeriod;
import com.disaster.alert.alertapi.domain.news.model.NewsRefreshPolicy;
import com.disaster.alert.alertapi.domain.news.model.NewsRegionName;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchQuery;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchStatus;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchThrottle;
import com.disaster.alert.alertapi.domain.news.model.NewsTitleFilter;
import com.disaster.alert.alertapi.domain.news.model.NewsTypeKeywords;
import com.disaster.alert.alertapi.domain.news.repository.EventNewsArticleRepository;
import com.disaster.alert.alertapi.domain.news.repository.EventNewsSearchRepository;
import com.disaster.alert.alertapi.domain.news.source.NewsSource;
import com.disaster.alert.alertapi.domain.news.source.NewsSourceException;
import com.disaster.alert.alertapi.global.translation.TranslationRequestCoalescer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

/**
 * 사건 관련 기사 조회(specs/010-news-event-link). 저장된 목록을 보고, 다시 찾아야 하면(R3) 이 요청 안에서
 * 출처를 불러 거르고 저장한 뒤 돌려준다(R1).
 *
 * <p>같은 사건의 동시 요청은 하나로 묶고, 출처 호출은 전역 간격 제한의 차례를 받아야 한다(R2). 출처·LLM 호출은
 * 트랜잭션 밖에서 하고 저장만 짧은 트랜잭션으로 한다 — 외부 호출 동안 DB 연결을 잡지 않기 위해서다.
 */
@Service
@Slf4j
public class EventNewsService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** 유형 이름으로는 기사를 찾을 수 없어 본문에서 LLM 핵심어를 뽑는 유형(FR-004a). */
    private static final String FREE_FORM_TYPE = "기타";
    /** 연속 실패가 이 횟수를 넘으면 사람이 조치할 상황으로 보고 error 를 한 번 남긴다(R10). */
    private static final int ERROR_AFTER_FAILURES = 20;

    private final DisasterAlertQueryService alertQueryService;
    private final EventQueryService eventQueryService;
    private final EventNewsSearchRepository searchRepository;
    private final EventNewsArticleRepository articleRepository;
    private final NewsSource newsSource;
    private final NewsKeywordExtractor keywordExtractor;
    private final NewsProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final NewsRefreshPolicy refreshPolicy;
    private final NewsSearchThrottle throttle;
    private final TranslationRequestCoalescer<Long, EventNewsResponse> coalescer = new TranslationRequestCoalescer<>();
    /** 단일 인스턴스 가정이라 메모리 카운터로 충분하다(R2). 출처 호출이 성공하면 0 으로 돌린다. */
    private final AtomicInteger consecutiveFailures = new AtomicInteger();

    public EventNewsService(DisasterAlertQueryService alertQueryService, EventQueryService eventQueryService,
                            EventNewsSearchRepository searchRepository, EventNewsArticleRepository articleRepository,
                            NewsSource newsSource, NewsKeywordExtractor keywordExtractor, NewsProperties properties,
                            TransactionTemplate transactionTemplate) {
        this.alertQueryService = alertQueryService;
        this.eventQueryService = eventQueryService;
        this.searchRepository = searchRepository;
        this.articleRepository = articleRepository;
        this.newsSource = newsSource;
        this.keywordExtractor = keywordExtractor;
        this.properties = properties;
        this.transactionTemplate = transactionTemplate;
        this.refreshPolicy = new NewsRefreshPolicy(properties.refreshHours());
        this.throttle = new NewsSearchThrottle(Clock.systemUTC(), properties.minIntervalMs(), properties.maxWaitMs(),
                Duration.ofMinutes(properties.refusalPauseMinutes()));
    }

    /** sn 알림이 지금 속한 사건의 관련 기사. 없는 sn 은 DISASTER_ALERT_NOT_FOUND. */
    public EventNewsResponse getNews(Long sn) {
        AlertSnLookup lookup = alertQueryService.findBySn(sn)
                .orElseThrow(() -> new CustomException(ErrorCode.DISASTER_ALERT_NOT_FOUND));
        Long representativeSn = lookup.representativeSn();
        if (lookup.eventId() == null || !properties.enabled()) {
            return EventNewsResponse.hidden(representativeSn);
        }
        EventNewsSubject subject = eventQueryService.newsSubject(lookup.eventId());
        // 실종자 사건은 이름이 검색어·기사에 섞이지 않도록 아예 찾지 않는다(FR-000, R7)
        if (subject.messages().stream().anyMatch(MissingPersonIdentity::isPerson)) {
            return EventNewsResponse.hidden(representativeSn);
        }
        try {
            return coalescer.coalesce(representativeSn, () -> resolve(representativeSn, subject));
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 병합된 요청 하나만 실행한다. 기록을 여기서 읽어야 앞선 실행자가 막 저장한 결과를 보고 다시 찾지 않는다.
     */
    private EventNewsResponse resolve(Long representativeSn, EventNewsSubject subject) {
        LocalDateTime now = LocalDateTime.now(KST);
        EventNewsSearch saved = searchRepository.findById(representativeSn).orElse(null);
        NewsSearchStatus lastStatus = saved == null ? null : saved.getStatus();
        LocalDateTime lastSearchedAt = saved == null ? null : saved.getSearchedAt();
        if (!refreshPolicy.shouldSearch(lastStatus, lastSearchedAt, subject.active(), now)) {
            return toResponse(saved);
        }
        if (!awaitTurn()) {
            return savedListOrUnavailable(representativeSn, saved);
        }
        return toResponse(search(representativeSn, subject, saved, now));
    }

    /** 출처 호출 차례를 받는다. 대기는 reserve() 가 maxWaitMs 이하로 보장한다. */
    private boolean awaitTurn() {
        long waitMs = throttle.reserve();
        if (waitMs < 0) {
            return false;
        }
        if (waitMs > 0) {
            try {
                Thread.sleep(waitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return true;
    }

    /** 검색어를 정하고 출처를 불러 거른 뒤 기록한다. 돌려주는 값은 저장된 검색 기록이다. */
    private EventNewsSearch search(Long representativeSn, EventNewsSubject subject, EventNewsSearch saved,
                                   LocalDateTime now) {
        NewsRegionName region = NewsRegionName.of(subject.primaryRegionName());
        boolean freeForm = isFreeFormType(subject.primaryDisasterType());
        List<String> keywords;
        if (!freeForm) {
            keywords = NewsTypeKeywords.of(subject.primaryDisasterType());
        } else if (saved != null && !saved.keywordList().isEmpty()) {
            // 기타 유형 핵심어는 사건당 한 번만 뽑고 재사용한다(FR-004a)
            keywords = saved.keywordList();
        } else {
            Optional<List<String>> extracted = keywordExtractor.extract(subject.messages(), region.aliases());
            if (extracted.isEmpty()) {
                return record(representativeSn, saved, NewsSearchStatus.FAILED, null, List.of(), now);
            }
            keywords = extracted.get();
            if (keywords.isEmpty()) {
                return record(representativeSn, saved, NewsSearchStatus.NONE, null, List.of(), now);
            }
        }
        List<String> keywordsToRemember = freeForm ? keywords : null;
        List<NewsItem> found;
        try {
            found = newsSource.search(new NewsSearchQuery(region.query(), keywords,
                    subject.firstAlertAt(), subject.lastAlertAt()));
            consecutiveFailures.set(0);
        } catch (NewsSourceException e) {
            handleSourceFailure(e);
            return record(representativeSn, saved, NewsSearchStatus.FAILED, keywordsToRemember, List.of(), now);
        }
        NewsPeriod period = new NewsPeriod(subject.firstAlertAt(), subject.lastAlertAt(), properties.graceDays());
        List<NewsItem> kept = NewsTitleFilter.filter(found, region, keywords, period, properties.maxArticles());
        NewsSearchStatus outcome = kept.isEmpty() ? NewsSearchStatus.NONE : NewsSearchStatus.FOUND;
        return record(representativeSn, saved, outcome, keywordsToRemember, kept, now);
    }

    /** 유형 이름이 검색어가 될 수 없는 경우 — "기타", 그리고 유형이 비어 있는 사건. */
    private static boolean isFreeFormType(String disasterType) {
        return disasterType == null || disasterType.isBlank() || FREE_FORM_TYPE.equals(disasterType);
    }

    private void handleSourceFailure(NewsSourceException e) {
        if (e.refused()) {
            throttle.recordRefusal();
            log.warn("기사 출처가 거부함 — {}분 동안 새 검색 중지: {}", properties.refusalPauseMinutes(), e.toString());
        }
        int failures = consecutiveFailures.incrementAndGet();
        if (failures == ERROR_AFTER_FAILURES + 1) {
            log.error("기사 출처가 {}회 연속 실패 — 출처 교체 또는 NEWS_ENABLED=false 검토: {}", failures, e.toString());
        } else {
            log.warn("기사 출처 실패(연속 {}회): {}", failures, e.toString());
        }
    }

    /**
     * 검색 결과를 기록한다. 저장된 기사가 있는 사건은 실패·0건으로 목록을 지우지 않고 FOUND 를 유지한 채 시각만
     * 갱신한다(data-model.md 상태 전이). 실패해도 시각을 갱신해야 요청마다 출처를 다시 부르지 않는다(FR-009).
     *
     * @param keywords 기억할 기타 유형 핵심어. 그 외 유형·추출 실패면 null
     */
    private EventNewsSearch record(Long representativeSn, EventNewsSearch saved, NewsSearchStatus outcome,
                                   List<String> keywords, List<NewsItem> items, LocalDateTime now) {
        boolean keepSavedList = saved != null && saved.getStatus() == NewsSearchStatus.FOUND && items.isEmpty();
        NewsSearchStatus status = keepSavedList ? NewsSearchStatus.FOUND : outcome;
        return transactionTemplate.execute(tx -> {
            EventNewsSearch record = saved == null ? EventNewsSearch.first(representativeSn, status, now) : saved;
            if (saved != null) {
                switch (status) {
                    case FOUND -> record.recordFound(now);
                    case NONE -> record.recordNone(now);
                    case FAILED -> record.recordFailed(now);
                }
            }
            if (keywords != null) {
                record.rememberKeywords(keywords);
            }
            if (!items.isEmpty()) {
                articleRepository.deleteByRepresentativeSn(representativeSn);
                articleRepository.saveAll(IntStream.range(0, items.size())
                        .mapToObj(i -> EventNewsArticle.of(representativeSn, items.get(i), i))
                        .toList());
            }
            return searchRepository.save(record);
        });
    }

    private EventNewsResponse toResponse(EventNewsSearch record) {
        Status status = switch (record.getStatus()) {
            case FOUND -> Status.FOUND;
            case NONE -> Status.NONE;
            case FAILED -> Status.UNAVAILABLE;
        };
        List<EventNewsResponse.Article> articles = status == Status.FOUND
                ? articleRepository.findByRepresentativeSnOrderByPositionAsc(record.getRepresentativeSn()).stream()
                        .map(EventNewsResponse.Article::from).toList()
                : List.of();
        return new EventNewsResponse(record.getRepresentativeSn(), status, newsSource.id(), record.getSearchedAt(),
                articles);
    }

    /** 지금 찾을 수 없을 때 — 저장된 목록이 있으면 그대로, 없으면 UNAVAILABLE(FR-007). */
    private EventNewsResponse savedListOrUnavailable(Long representativeSn, EventNewsSearch saved) {
        if (saved != null && saved.getStatus() == NewsSearchStatus.FOUND) {
            return toResponse(saved);
        }
        LocalDateTime searchedAt = saved == null ? null : saved.getSearchedAt();
        return new EventNewsResponse(representativeSn, Status.UNAVAILABLE, newsSource.id(), searchedAt, List.of());
    }
}
