package com.disaster.alert.alertapi.domain.news.source;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class YonhapNewsPageTest {

    @Test
    @DisplayName("기사를 읽고, 삭제 표시한 것은 번호만 따로 모은다")
    void parsesArticlesAndDeletions() {
        YonhapNewsPage page = YonhapNewsPage.parse("""
                {"header":{"resultCode":"00"},"totalCount":62007,"body":[
                 {"YNA_NO":23474,"YNA_TTL":"광명 아파트 9층 화재로 모자 이송","YNA_REG_YMD":"2026-11-26","CRT_DT":"2026/11/26 09:33:18","DEL_YN":"N"},
                 {"YNA_NO":23475,"YNA_TTL":"제주 만장굴 임시 휴관","YNA_REG_YMD":"2026-11-26","CRT_DT":"2026/11/28 10:00:00","DEL_YN":"N"},
                 {"YNA_NO":23476,"YNA_TTL":"삭제된 기사","YNA_REG_YMD":"2026-11-26","CRT_DT":"2026/11/26 11:00:00","DEL_YN":"Y"}]}
                """);

        assertThat(page.totalCount()).isEqualTo(62007);
        assertThat(page.articles()).extracting(a -> a.getYnaNo()).containsExactly(23474L, 23475L);
        // 생성 일시가 등록일과 같은 날이면 그 시각, 다른 날(나중에 넣은 것)이면 등록일 0시
        assertThat(page.articles()).extracting(a -> a.getPublishedAt())
                .containsExactly(LocalDateTime.of(2026, 11, 26, 9, 33, 18), LocalDateTime.of(2026, 11, 26, 0, 0));
        assertThat(page.deletedIds()).containsExactly(23476L);
    }

    @Test
    @DisplayName("키 만료 같은 오류 응답은 0건이 아니라 오류다")
    void rejectsErrorResponse() {
        assertThatThrownBy(() -> YonhapNewsPage.parse(
                "{\"header\":{\"resultCode\":\"31\",\"errorMsg\":\"기한만료된 서비스키\"}}"))
                .isInstanceOf(NewsFeedException.class)
                .hasMessageContaining("31");
    }
}
