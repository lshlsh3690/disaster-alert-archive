package com.disaster.alert.alertapi.domain.news.source;

import com.disaster.alert.alertapi.domain.news.config.NewsProperties;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Duration;

/** 재난안전데이터공유플랫폼의 연합뉴스 API(DSSP-IF-10747) 호출. 하루 1,000회 한도. */
@Component
public class YonhapNewsClient {

    private static final String URL = "https://www.safetydata.go.kr/V2/api/DSSP-IF-10747";

    private final NewsProperties properties;
    private final RestClient restClient;

    public YonhapNewsClient(NewsProperties properties) {
        this.properties = properties;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(60));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /** 키가 없으면 수집하지 않는다. */
    public boolean configured() {
        return StringUtils.hasText(properties.yonhapServiceKey());
    }

    public YonhapNewsPage fetch(int pageNo, int numOfRows) {
        URI uri = UriComponentsBuilder.fromUriString(URL)
                .queryParam("serviceKey", "{key}")
                .queryParam("pageNo", pageNo)
                .queryParam("numOfRows", numOfRows)
                .queryParam("returnType", "json")
                .encode()
                .buildAndExpand(properties.yonhapServiceKey())
                .toUri();
        try {
            return YonhapNewsPage.parse(restClient.get().uri(uri).retrieve().body(String.class));
        } catch (RestClientException e) {
            // 예외 메시지에 서비스 키가 든 주소가 담길 수 있어 종류만 남긴다
            throw new NewsFeedException("연합뉴스 API 호출 실패(pageNo=" + pageNo + "): " + e.getClass().getSimpleName());
        }
    }
}
