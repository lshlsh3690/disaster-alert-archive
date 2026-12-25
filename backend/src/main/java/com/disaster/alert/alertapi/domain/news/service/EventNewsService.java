package com.disaster.alert.alertapi.domain.news.service;

import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.disasteralert.dto.AlertSummary;
import com.disaster.alert.alertapi.domain.disasteralert.service.DisasterAlertQueryService;
import com.disaster.alert.alertapi.domain.event.dto.EventNewsSubject;
import com.disaster.alert.alertapi.domain.event.model.DisasterEvent;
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
import com.disaster.alert.alertapi.domain.news.model.NewsSearchRegions;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchLink;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchStatus;
import com.disaster.alert.alertapi.domain.news.model.NewsTitleFilter;
import com.disaster.alert.alertapi.domain.news.model.NewsTypeKeywords;
import com.disaster.alert.alertapi.domain.news.repository.EventNewsArticleRepository;
import com.disaster.alert.alertapi.domain.news.repository.EventNewsSearchRepository;
import com.disaster.alert.alertapi.domain.news.source.NewsSource;
import com.disaster.alert.alertapi.global.translation.TranslationRequestCoalescer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * 사건 관련 기사 조회(specs/010-news-event-link). 저장된 목록을 보고, 다시 찾아야 하면 모아 둔 기사에서 걸러
 * 저장한 뒤 돌려준다.
 *
 * <p>같은 사건의 동시 요청은 하나로 묶는다 — 기타 유형의 유료 핵심어 추출을 한 번만 하려고. LLM 호출은
 * 트랜잭션 밖에서 하고 저장만 짧은 트랜잭션으로 한다.
 */
@Service
@RequiredArgsConstructor
public class EventNewsService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final DisasterAlertQueryService alertQueryService;
    private final EventQueryService eventQueryService;
    private final EventNewsSearchRepository searchRepository;
    private final EventNewsArticleRepository articleRepository;
    private final NewsSource newsSource;
    private final NewsKeywordExtractor keywordExtractor;
    private final NewsProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final NewsRefreshPolicy refreshPolicy;
    private final TranslationRequestCoalescer<Long, EventNewsResponse> coalescer = new TranslationRequestCoalescer<>();

    /** sn 알림이 지금 속한 사건의 관련 기사. 없는 sn 은 DISASTER_ALERT_NOT_FOUND. */
    public EventNewsResponse getNews(Long sn) {
        // sn으로 알림 요약(속한 이벤트 ID, 그 이벤트의 대표 sn)을 가져옴. 수집된 적 없는 sn 이면 404
        AlertSummary lookup = alertQueryService.findAlertSummary(sn)
                .orElseThrow(() -> new CustomException(ErrorCode.DISASTER_ALERT_NOT_FOUND));
        // sn이 속한 이벤트의 대표 sn 번호(가장 먼저 발령된 알림). 기사는 이 번호로 저장·조회한다. 이벤트가 없으면 null
        Long representativeSn = lookup.representativeSn();
        // sn이 속한 이벤트가 없거나 기사 기능이 꺼져 있으면(news.enabled=false) 아무것도 보여주지 않는다(HIDDEN)
        if (lookup.eventId() == null || !properties.enabled()) {
            return EventNewsResponse.hidden(representativeSn);
        }
        // 기사 검색에 필요한 이벤트 정보를 가져옴(재난 유형, 대표 지역, 첫·마지막 알림 시각, 진행 여부, 문자 본문, 알림별 지역명)
        EventNewsSubject subject = eventQueryService.newsSubject(lookup.eventId());
        // 실종자 사건은 이름이 검색어·기사에 섞이지 않도록 아예 찾지 않는다(FR-000, R7)
        if (subject.messages().stream().anyMatch(MissingPersonIdentity::isMissingNotice)) {
            return EventNewsResponse.hidden(representativeSn);
        }
        // 대표 지역이 없는 사건(primary_region_name 은 NULL 허용)은 지역으로 거를 수 없어 기사를 찾지 않는다
        if (subject.primaryRegionName() == null || subject.primaryRegionName().isBlank()) {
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
            return toResponse(saved, subject);
        }
        return toResponse(search(representativeSn, subject, saved, now), subject);
    }

    /** 검색어를 정하고 모아 둔 기사에서 거른 뒤 기록한다. */
    private EventNewsSearch search(Long representativeSn, EventNewsSubject subject, EventNewsSearch saved,
                                   LocalDateTime now) {
        List<NewsRegionName> regions = NewsSearchRegions
                .select(subject.primaryRegionName(), subject.regionNamesByAlert()).stream()
                .map(NewsRegionName::of)
                .toList();
        List<String> regionQueries = regions.stream().map(NewsRegionName::query).distinct().toList();
        // 출처는 핵심어로 거르지 않고 기간의 기사를 돌려준다. 대표 지역 기사가 없으면 유료 핵심어 추출을 하지 않는다
        List<NewsItem> found = newsSource.search(new NewsSearchQuery(regionQueries, List.of(),
                subject.firstAlertAt(), subject.lastAlertAt()));
        if (!NewsTitleFilter.mentionsRegion(found, regions.get(0))) {
            return record(representativeSn, saved, NewsSearchStatus.NONE, null, List.of(), now);
        }
        // 기타·UNKNOWN·etc 처럼 유형 이름이 검색어가 될 수 없으면 본문에서 핵심어를 뽑는다(FR-004a)
        boolean freeForm = !DisasterEvent.isInformativeType(subject.primaryDisasterType());
        Optional<List<String>> chosen = freeForm
                ? freeFormKeywords(subject, saved, regions)
                : Optional.of(NewsTypeKeywords.of(subject.primaryDisasterType()));
        if (chosen.isEmpty()) {
            return record(representativeSn, saved, NewsSearchStatus.FAILED, null, List.of(), now);
        }
        List<String> keywords = chosen.get();
        List<String> keywordsToRemember = freeForm ? keywords : null;
        if (keywords.isEmpty()) {
            return record(representativeSn, saved, NewsSearchStatus.NONE, keywordsToRemember, List.of(), now);
        }
        // 제목에는 대표 지역(첫 원소)이 있어야 남긴다(2026-11-29 사용자 결정)
        NewsPeriod period = NewsPeriod.of(subject.primaryDisasterType(), subject.firstAlertAt(),
                subject.lastAlertAt(), properties.graceDays());
        List<NewsItem> kept = NewsTitleFilter.filter(found, regions.get(0), keywords, period, properties.maxArticles());
        NewsSearchStatus outcome = kept.isEmpty() ? NewsSearchStatus.NONE : NewsSearchStatus.FOUND;
        return record(representativeSn, saved, outcome, keywordsToRemember, kept, now);
    }

    /** 기타 유형 핵심어는 사건당 한 번만 뽑고, 없었다는 결과까지 재사용한다(FR-004a). 추출 실패면 빈 값. */
    private Optional<List<String>> freeFormKeywords(EventNewsSubject subject, EventNewsSearch saved,
                                                    List<NewsRegionName> regions) {
        if (saved != null && saved.keywordsExtracted()) {
            return Optional.of(saved.keywordList());
        }
        return keywordExtractor.extract(subject.messages(),
                regions.stream().flatMap(r -> r.aliases().stream()).distinct().toList());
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

    private EventNewsResponse toResponse(EventNewsSearch record, EventNewsSubject subject) {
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
                articles, searchUrl(subject));
    }

    /** 기사가 없을 때 화면이 여는 검색 — 대표 지역과, 뜻이 있는 유형이면 유형 이름. */
    private static String searchUrl(EventNewsSubject subject) {
        String region = NewsRegionName.of(subject.primaryRegionName()).query();
        String type = DisasterEvent.isInformativeType(subject.primaryDisasterType())
                ? " " + subject.primaryDisasterType() : "";
        return NewsSearchLink.of(region + type);
    }
}
