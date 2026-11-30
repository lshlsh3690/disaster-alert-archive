package com.disaster.alert.alertapi.domain.news.source;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.disaster.alert.alertapi.domain.news.model.NewsFeedArticle;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * 연합뉴스 API 응답 한 쪽.
 *
 * @param totalCount 출처가 가진 전체 건수(마지막 쪽 번호 계산용)
 * @param articles   저장할 기사
 * @param deletedIds 출처에서 삭제 표시한 기사 번호
 */
public record YonhapNewsPage(int totalCount, List<NewsFeedArticle> articles, List<Long> deletedIds) {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final DateTimeFormatter CREATED_FORMAT = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss");
    private static final int TITLE_LENGTH = 500;

    public static YonhapNewsPage parse(String json) {
        JsonNode root = readTree(json);
        String code = root.path("header").path("resultCode").asText();
        if (!"00".equals(code)) {
            throw new NewsFeedException("연합뉴스 API 오류 응답: resultCode=" + code + " "
                    + root.path("header").path("errorMsg").asText());
        }
        List<NewsFeedArticle> articles = new ArrayList<>();
        List<Long> deletedIds = new ArrayList<>();
        for (JsonNode row : root.path("body")) {
            long ynaNo = row.path("YNA_NO").asLong();
            String title = row.path("YNA_TTL").asText().trim();
            LocalDateTime publishedAt = publishedAt(row.path("YNA_REG_YMD").asText(), row.path("CRT_DT").asText());
            if ("Y".equals(row.path("DEL_YN").asText())) {
                deletedIds.add(ynaNo);
            } else if (ynaNo > 0 && !title.isEmpty() && publishedAt != null) {
                articles.add(new NewsFeedArticle(ynaNo,
                        title.length() > TITLE_LENGTH ? title.substring(0, TITLE_LENGTH) : title, publishedAt));
            }
        }
        return new YonhapNewsPage(root.path("totalCount").asInt(), articles, deletedIds);
    }

    private static JsonNode readTree(String json) {
        try {
            return MAPPER.readTree(json == null ? "" : json);
        } catch (JsonProcessingException e) {
            throw new NewsFeedException("연합뉴스 API 응답이 JSON 이 아니다");
        }
    }

    /** 등록일(YNA_REG_YMD)에는 시각이 없다. 생성 일시가 같은 날이면 그 시각을 쓴다. 날짜를 못 읽으면 null. */
    private static LocalDateTime publishedAt(String registeredDate, String createdAt) {
        try {
            LocalDate date = LocalDate.parse(registeredDate);
            try {
                LocalDateTime created = LocalDateTime.parse(createdAt, CREATED_FORMAT);
                return created.toLocalDate().equals(date) ? created : date.atStartOfDay();
            } catch (DateTimeParseException e) {
                return date.atStartOfDay();
            }
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
