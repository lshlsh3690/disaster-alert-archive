package com.disaster.alert.alertapi.domain.news.source;

import com.disaster.alert.alertapi.domain.news.config.NewsProperties;
import com.disaster.alert.alertapi.domain.news.model.NewsItem;
import com.disaster.alert.alertapi.domain.news.model.NewsSearchQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 구글 뉴스 RSS 검색 출처(research R4). 비공식 기능이라 거부·형식 변경에 대비해 거부와 일시 실패를 나눠 던진다.
 *
 * <p>공용 {@code RestTemplate}(읽기 30초)을 쓰지 않는다 — 기사 검색은 사용자 요청 안에서 동기로 돌아(R1),
 * 출처가 느리면 요청 스레드를 오래 잡기 때문이다.
 */
@Component
@RequiredArgsConstructor
public class GoogleNewsRssSource implements NewsSource {

    private static final String ID = "GOOGLE_NEWS";
    private static final String SEARCH_URL = "https://news.google.com/rss/search";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration READ_TIMEOUT = Duration.ofSeconds(5);
    // 자동화 클라이언트 이름으로 부르면 거부되기 쉬워 일반 브라우저 문자열을 쓴다
    private static final String USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    // 구글 검색 연산자는 일 단위라 전날부터 묻는다(정확한 기간은 NewsPeriod 가 다시 거른다)
    private static final int AFTER_DAYS_BEFORE_FIRST = 1;

    private final RestClient restClient = buildRestClient();
    private final NewsProperties newsProperties;

    private static RestClient buildRestClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(CONNECT_TIMEOUT);
        factory.setReadTimeout(READ_TIMEOUT);
        return RestClient.builder()
                .requestFactory(factory)
                .defaultHeader(HttpHeaders.USER_AGENT, USER_AGENT)
                .build();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public List<NewsItem> search(NewsSearchQuery query) {
        String xml = fetch(searchUri(query));
        try {
            return GoogleNewsRssParser.parse(xml);
        } catch (IllegalArgumentException e) {
            // 200 인데 XML 로 읽히지 않으면 차단 페이지 등으로 본다 — 계속 부르면 더 막히므로 거부로 다룬다
            throw NewsSourceException.refused("구글 뉴스 응답이 RSS 가 아님: " + e.getCause());
        }
    }

    /**
     * {@code {지역} (k1 OR k2) after:{첫 알림 전날} before:{마지막 알림 + 여유일수 + 1일}}, 한국어·한국 지역판.
     * before: 는 그날을 포함하지 않으므로 {@code news.grace-days} 를 다 받으려면 하루를 더 둔다 — 이 값이
     * {@link com.disaster.alert.alertapi.domain.news.model.NewsPeriod} 가 기사를 다시 거르는 기준과
     * 어긋나면, 설정을 늘려도 구글이 애초에 기사를 안 주는 조용한 축소가 생긴다(code-reviewer 지적).
     */
    URI searchUri(NewsSearchQuery query) {
        String keywords = query.keywords().stream()
                .map(GoogleNewsRssSource::quoteIfPhrase)
                .collect(Collectors.joining(" OR ", "(", ")"));
        String q = regionTerm(query.regions()) + " " + keywords
                + " after:" + query.from().toLocalDate().minusDays(AFTER_DAYS_BEFORE_FIRST)
                + " before:" + query.to().toLocalDate().plusDays(newsProperties.graceDays() + 1L);
        // 변수로 넘겨 엄격하게 인코딩한다 — 리터럴로 두면 검색어 속 '+' 같은 문자가 그대로 나가 공백으로 읽힌다
        return UriComponentsBuilder.fromUriString(SEARCH_URL)
                .queryParam("q", "{q}")
                .queryParam("hl", "ko")
                .queryParam("gl", "KR")
                .queryParam("ceid", "KR:ko")
                .encode()
                .buildAndExpand(q)
                .toUri();
    }

    /**
     * 띄어쓴 핵심어는 묶지 않으면 OR 가 단어 하나에만 걸려 검색 뜻이 바뀐다. LLM이 준 핵심어에 따옴표가
     * 섞여 있으면 묶었을 때 구문이 깨지고, 맨 앞이 "-"면 구글이 제외 연산자로 읽으므로 둘 다 지운다
     * (code-reviewer 지적 — NewsKeywordSanitizer 는 이 둘을 거르지 않는다).
     */
    private static String quoteIfPhrase(String keyword) {
        String cleaned = keyword.replace("\"", "");
        while (cleaned.startsWith("-")) {
            cleaned = cleaned.substring(1);
        }
        return cleaned.contains(" ") ? "\"" + cleaned + "\"" : cleaned;
    }

    /** 한 곳이면 그대로, 여러 곳이면 OR 묶음. "부산 중구"처럼 두 단어인 지역은 괄호로 묶어야 OR 가 흐트러지지 않는다. */
    private static String regionTerm(List<String> regions) {
        if (regions.size() == 1) {
            return regions.get(0);
        }
        return regions.stream()
                .map(region -> region.contains(" ") ? "(" + region + ")" : region)
                .collect(Collectors.joining(" OR ", "(", ")"));
    }

    private String fetch(URI uri) {
        try {
            return restClient.get().uri(uri).exchange((request, response) -> {
                int status = response.getStatusCode().value();
                if (status == 429 || status == 503) {
                    throw NewsSourceException.refused("구글 뉴스가 거부함: HTTP " + status);
                }
                if (!response.getStatusCode().is2xxSuccessful()) {
                    throw NewsSourceException.failed("구글 뉴스 응답 실패: HTTP " + status, null);
                }
                MediaType contentType = response.getHeaders().getContentType();
                if (contentType != null && contentType.isCompatibleWith(MediaType.TEXT_HTML)) {
                    // 과다 요청 시 RSS 대신 사람 확인(차단) 페이지가 온다
                    throw NewsSourceException.refused("구글 뉴스 응답이 RSS 가 아님: " + contentType);
                }
                Charset charset = contentType != null && contentType.getCharset() != null
                        ? contentType.getCharset()
                        : StandardCharsets.UTF_8;
                return new String(response.getBody().readAllBytes(), charset);
            });
        } catch (RestClientException e) {
            // 시간 초과·연결 실패·응답 읽기 실패 — 일시적이라 거부와 달리 검색을 멈추지 않는다
            throw NewsSourceException.failed("구글 뉴스 호출 실패: " + e.getMessage(), e);
        }
    }
}
