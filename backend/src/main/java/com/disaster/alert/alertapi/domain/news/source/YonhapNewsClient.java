package com.disaster.alert.alertapi.domain.news.source;

import com.disaster.alert.alertapi.domain.news.model.NewsFeedArticle;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/** 연합뉴스가 공개하는 RSS 를 받는다. 키가 필요 없다. */
@Component
public class YonhapNewsClient {

    private final RestClient restClient;

    public YonhapNewsClient() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(30));
        this.restClient = RestClient.builder().requestFactory(factory).build();
    }

    /**
     * 피드 하나를 받아 기사 목록으로 돌려준다.
     *
     * <p>feedUrl : RSS 주소
     *
     * <p>feedUrl -> [기사]
     * <p>예 : https://www.yna.co.kr/rss/local.xml -> [최신 기사 120건]
     */
    public List<NewsFeedArticle> fetch(String feedUrl) {
        try {
            byte[] body = restClient.get().uri(URI.create(feedUrl)).retrieve().body(byte[].class);
            return YonhapNewsRss.parse(body == null ? "" : new String(body, StandardCharsets.UTF_8));
        } catch (RestClientException e) {
            throw new NewsFeedException("연합뉴스 RSS 호출 실패(" + feedUrl + "): " + e.getClass().getSimpleName());
        }
    }
}
