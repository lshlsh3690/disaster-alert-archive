package com.disaster.alert.alertapi.domain.news.service;

import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.domain.disasteralert.repository.DisasterAlertRepository;
import com.disaster.alert.alertapi.domain.event.model.DisasterEvent;
import com.disaster.alert.alertapi.domain.event.model.MergeMethod;
import com.disaster.alert.alertapi.domain.event.repository.DisasterEventRepository;
import com.disaster.alert.alertapi.domain.news.dto.EventNewsResponse;
import com.disaster.alert.alertapi.domain.news.model.NewsItem;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchQuery;
import com.disaster.alert.alertapi.domain.news.repository.EventNewsArticleRepository;
import com.disaster.alert.alertapi.domain.news.source.NewsSource;
import com.disaster.alert.alertapi.global.testsupport.IntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 기사 조회 조율(sn 해석 → 다시 찾을지 → 출처 → 거르기 → 저장)을 실제 Postgres 로 검증한다.
 *
 * <p>출처·핵심어 추출기는 가짜 빈이라 외부 호출이 없다. 데이터는 실제 사건이 없는 1999년에 넣고 테스트 트랜잭션과
 * 함께 롤백된다. 1999년 사건은 오래전에 끝났으므로 모두 "종료된 사건"이다.
 */
@IntegrationTest
@Transactional
class EventNewsServiceIntegrationTest {

    private static final LocalDateTime FIRST_ALERT_AT = LocalDateTime.of(1999, 5, 1, 10, 0);
    private static final long SN = 990_000_101L;

    @Autowired
    private EventNewsService eventNewsService;
    @Autowired
    private com.disaster.alert.alertapi.domain.event.service.EventQueryService eventQueryService;
    @Autowired
    private DisasterEventRepository eventRepository;
    @Autowired
    private DisasterAlertRepository alertRepository;
    @Autowired
    private EventNewsArticleRepository articleRepository;

    @MockitoBean
    private NewsSource newsSource;
    @MockitoBean
    private NewsKeywordExtractor keywordExtractor;

    @Test
    @DisplayName("처음 요청은 출처를 한 번 부르고 제목 조건을 통과한 기사만 저장해 FOUND 로 돌려준다")
    void 처음_요청은_출처를_불러_저장한다() {
        saveAlert(SN, "청도군 호우경보, 하천 접근 금지", saveEvent("호우"));
        when(newsSource.id()).thenReturn("GOOGLE_NEWS");
        when(newsSource.search(any())).thenReturn(List.of(
                item("청도 호우로 도로 침수", "https://news.example/1"),
                // 지역은 맞지만 핵심어(호우·폭우·침수)가 없다 — 걸러져야 한다
                item("청도 반시 축제 개막", "https://news.example/2")));

        EventNewsResponse response = eventNewsService.getNews(SN);

        assertThat(response.status()).isEqualTo(EventNewsResponse.Status.FOUND);
        assertThat(response.representativeSn()).isEqualTo(SN);
        assertThat(response.source()).isEqualTo("GOOGLE_NEWS");
        assertThat(response.searchedAt()).isNotNull();
        assertThat(response.articles()).extracting(EventNewsResponse.Article::url)
                .containsExactly("https://news.example/1");
        assertThat(articleRepository.findByRepresentativeSnOrderByPositionAsc(SN))
                .extracting(a -> a.getUrl()).containsExactly("https://news.example/1");
        verify(newsSource, times(1)).search(any());
    }

    @Test
    @DisplayName("종료된 사건의 두 번째 요청은 출처를 부르지 않고 저장된 목록을 FOUND 로 돌려준다")
    void 종료된_사건의_두번째_요청은_출처를_부르지_않는다() {
        saveAlert(SN, "청도군 호우경보, 하천 접근 금지", saveEvent("호우"));
        when(newsSource.id()).thenReturn("GOOGLE_NEWS");
        when(newsSource.search(any())).thenReturn(List.of(item("청도 호우로 도로 침수", "https://news.example/1")));

        eventNewsService.getNews(SN);
        EventNewsResponse second = eventNewsService.getNews(SN);

        assertThat(second.status()).isEqualTo(EventNewsResponse.Status.FOUND);
        assertThat(second.articles()).extracting(EventNewsResponse.Article::url)
                .containsExactly("https://news.example/1");
        verify(newsSource, times(1)).search(any());
    }

    @Test
    @DisplayName("실종자 사건은 HIDDEN 이고 출처·핵심어 추출기를 부르지 않는다")
    void 실종자_사건은_찾지_않는다() {
        saveAlert(SN, "청도군에서 실종된 홍길동씨(남,78세)를 찾습니다. 170cm", saveEvent("기타"));

        EventNewsResponse response = eventNewsService.getNews(SN);

        assertThat(response.status()).isEqualTo(EventNewsResponse.Status.HIDDEN);
        assertThat(response.source()).isNull();
        assertThat(response.articles()).isEmpty();
        verifyNoInteractions(newsSource, keywordExtractor);
    }

    @Test
    @DisplayName("유형 없이 UNKNOWN 으로 저장된 사건은 유형 이름이 아니라 본문 핵심어로 검색한다")
    void 유형_없는_사건은_본문_핵심어로_검색한다() {
        // 유형 없는 알림으로 만든 사건은 "UNKNOWN" 이 저장된다. 그 글자를 검색어로 쓰면 기사가 영원히 안 붙는다
        saveAlert(SN, "청도군 낙석 발생, 도로 우회 바랍니다", saveEvent("UNKNOWN"));
        when(newsSource.id()).thenReturn("GOOGLE_NEWS");
        when(keywordExtractor.extract(any(), any())).thenReturn(Optional.of(List.of("낙석")));
        when(newsSource.search(any())).thenReturn(List.of(item("청도 낙석으로 도로 통제", "https://news.example/3")));

        EventNewsResponse response = eventNewsService.getNews(SN);

        ArgumentCaptor<NewsSearchQuery> query = ArgumentCaptor.forClass(NewsSearchQuery.class);
        verify(newsSource).search(query.capture());
        assertThat(response.articles()).extracting(EventNewsResponse.Article::url)
                .containsExactly("https://news.example/3");
        assertThat(response.status()).isEqualTo(EventNewsResponse.Status.FOUND);
    }

    @Test
    @DisplayName("대표 지역 기사가 하나도 없으면 유료 핵심어 추출을 하지 않고 NONE 이다")
    void 지역_기사가_없으면_핵심어를_뽑지_않는다() {
        saveAlert(SN, "청도군 낙석 발생, 도로 우회 바랍니다", saveEvent("UNKNOWN"));
        when(newsSource.id()).thenReturn("GOOGLE_NEWS");
        when(newsSource.search(any())).thenReturn(List.of(item("밀양 낙석으로 도로 통제", "https://news.example/6")));

        EventNewsResponse response = eventNewsService.getNews(SN);

        assertThat(response.status()).isEqualTo(EventNewsResponse.Status.NONE);
        verifyNoInteractions(keywordExtractor);
    }

    @Test
    @DisplayName("문자가 번진 시군구는 검색어에만 더하고, 제목에는 대표 지역이 있어야 남긴다")
    void 번진_지역은_검색어에만_더한다() {
        DisasterEvent event = saveEvent("호우");
        saveAlert(SN, "청도군 호우경보, 하천 접근 금지", event);
        DisasterAlert spread = DisasterAlert.builder()
                .sn(SN + 1).message("밀양시 호우로 하천 범람").disasterType("호우")
                .createdAt(FIRST_ALERT_AT.plusHours(1)).build();
        spread.assignToEvent(event, 2, null, MergeMethod.SEED);
        spread.addRegionCode("4827000000"); // 경상남도 밀양시
        alertRepository.saveAndFlush(spread);
        when(newsSource.id()).thenReturn("GOOGLE_NEWS");
        when(newsSource.search(any())).thenReturn(List.of(
                item("밀양 호우로 하천 범람", "https://news.example/4"),
                item("청도 호우, 밀양까지 하천 범람", "https://news.example/5")));

        EventNewsResponse response = eventNewsService.getNews(SN);

        ArgumentCaptor<NewsSearchQuery> query = ArgumentCaptor.forClass(NewsSearchQuery.class);
        verify(newsSource).search(query.capture());
        assertThat(query.getValue().regions()).containsExactly("청도", "밀양");
        assertThat(response.articles()).extracting(EventNewsResponse.Article::url)
                .containsExactly("https://news.example/5");
    }

    @Test
    @DisplayName("수집된 적 없는 sn 은 DISASTER_ALERT_NOT_FOUND")
    void 없는_sn은_오류() {
        assertThatThrownBy(() -> eventNewsService.getNews(990_000_999L))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.DISASTER_ALERT_NOT_FOUND));
    }

    // ── 테스트 데이터 ───────────────────────────────────────────

    private DisasterEvent saveEvent(String type) {
        return eventRepository.saveAndFlush(DisasterEvent.builder()
                .eventTitle("기사 테스트 사건")
                .primaryDisasterType(type)
                .primaryRegionName("경상북도 청도군")
                .firstAlertAt(FIRST_ALERT_AT)
                .lastAlertAt(FIRST_ALERT_AT)
                .alertCount(1)
                .cooldownHours(72)
                .build());
    }

    private void saveAlert(long sn, String message, DisasterEvent event) {
        DisasterAlert alert = DisasterAlert.builder()
                .sn(sn)
                .message(message)
                .disasterType(event.getPrimaryDisasterType())
                .createdAt(FIRST_ALERT_AT)
                .build();
        alert.assignToEvent(event, 1, null, MergeMethod.SEED);
        alertRepository.saveAndFlush(alert);
    }

    /** 사건 기간 안(첫 알림 당일 오후)에 발행된 기사. */
    private static NewsItem item(String title, String url) {
        return new NewsItem(title, "테스트일보", url, FIRST_ALERT_AT.plusHours(2), null);
    }

    @Test
    @DisplayName("실종자 사건의 상세 응답은 missingPerson 이라 화면이 기사 영역을 처음부터 두지 않는다")
    void 실종자_사건_상세는_표시를_알린다() {
        DisasterEvent person = saveEvent("기타");
        saveAlert(SN, "청도군에서 실종된 홍길동씨(남,78세)를 찾습니다. 170cm", person);
        DisasterEvent rain = saveEvent("호우");
        saveAlert(SN + 5, "청도군 호우경보, 하천 접근 금지", rain);

        assertThat(eventQueryService.detail(person.getId(), "ko").missingPerson()).isTrue();
        assertThat(eventQueryService.detail(rain.getId(), "ko").missingPerson()).isFalse();
    }
}
