package com.disaster.alert.alertapi.domain.news.model;

import java.time.LocalDateTime;

/**
 * 출처에서 찾은 기사 한 건(출처와 무관한 형태, FR-010).
 *
 * @param title       출처가 붙인 " - 언론사" 꼬리를 뗀 제목(FR-012)
 * @param press       언론사 이름. 출처가 주지 않으면 null
 * @param url         기사 링크. 한 사건 안에서 기사를 식별한다
 * @param publishedAt 발행 시각(한국 시간)
 * @param imageUrl    사진 주소. 없으면 null
 */
public record NewsItem(String title, String press, String url, LocalDateTime publishedAt, String imageUrl) {
}
