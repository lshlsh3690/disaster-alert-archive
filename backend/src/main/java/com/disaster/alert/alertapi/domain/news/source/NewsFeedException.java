package com.disaster.alert.alertapi.domain.news.source;

/** 뉴스 수집 실패. 메시지에 서비스 키가 든 주소를 넣지 않는다. */
public class NewsFeedException extends RuntimeException {

    public NewsFeedException(String message) {
        super(message);
    }
}
