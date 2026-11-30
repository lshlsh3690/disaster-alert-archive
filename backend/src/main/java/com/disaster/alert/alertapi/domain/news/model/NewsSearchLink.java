package com.disaster.alert.alertapi.domain.news.model;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** 뉴스 검색 결과를 여는 주소. 아무것도 가져오지 않는 단순 링크다. */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class NewsSearchLink {

    private static final String BASE = "https://search.naver.com/search.naver?where=news&query=";
    // 한글은 인코딩하면 글자당 9자가 된다. 링크 열(1000자)을 넘지 않게 앞부분만 쓴다
    private static final int MAX_QUERY_LENGTH = 60;

    public static String of(String query) {
        String trimmed = query.length() > MAX_QUERY_LENGTH ? query.substring(0, MAX_QUERY_LENGTH) : query;
        return BASE + URLEncoder.encode(trimmed, StandardCharsets.UTF_8);
    }
}
