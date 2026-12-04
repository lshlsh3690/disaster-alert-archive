package com.disaster.alert.alertapi.domain.news.source;

/**
 * 기사 출처 호출 실패. 사용자 요청의 오류가 아니라 정상 흐름에서 생기는 외부 실패라 {@code CustomException}/
 * {@code ErrorCode} 로 응답하지 않고, 서비스가 받아 상태값(UNAVAILABLE)으로 바꾼다.
 *
 * <p>{@link #refused()} 가 true 면 출처가 과다 요청 등으로 거부한 것(HTTP 429·503, RSS 가 아닌 응답) — 호출한 쪽은
 * 일정 시간 새 검색을 멈춘다(FR-009). false 면 일시적 실패(시간 초과·연결 실패 등)다.
 */
public class NewsSourceException extends RuntimeException {

    private final boolean refused;

    private NewsSourceException(String message, boolean refused, Throwable cause) {
        super(message, cause);
        this.refused = refused;
    }

    public static NewsSourceException refused(String message) {
        return new NewsSourceException(message, true, null);
    }

    public static NewsSourceException failed(String message, Throwable cause) {
        return new NewsSourceException(message, false, cause);
    }

    public boolean refused() {
        return refused;
    }
}
