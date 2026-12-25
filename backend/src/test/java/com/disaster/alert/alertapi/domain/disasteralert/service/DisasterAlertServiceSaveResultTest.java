package com.disaster.alert.alertapi.domain.disasteralert.service;

import com.disaster.alert.alertapi.api.DisasterOpenApiClient;
import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.disasteralert.constant.StatsCacheNames;
import com.disaster.alert.alertapi.domain.disasteralert.dto.SaveResult;
import com.disaster.alert.alertapi.domain.disasteralert.model.DisasterAlert;
import com.disaster.alert.alertapi.domain.disasteralert.repository.DisasterAlertRepository;
import com.disaster.alert.alertapi.domain.disasteralert.repository.DisasterAlertTranslationRepository;
import com.disaster.alert.alertapi.domain.legaldistrict.service.LegalDistrictTranslationService;
import com.disaster.alert.alertapi.domain.weather.repository.WeatherHourlyCorrelationRollupRepository;
import com.disaster.alert.alertapi.global.service.LegalDistrictCache;
import com.disaster.alert.alertapi.global.translation.TranslationService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.AnnotationCacheOperationSource;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.cache.interceptor.CacheInterceptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DisasterAlertServiceSaveResultTest {

    private final DisasterAlertRepository alertRepository = mock(DisasterAlertRepository.class);
    private final DisasterAlertService service = new DisasterAlertService(alertRepository,
            mock(DisasterAlertTranslationRepository.class), mock(AgencyService.class),
            mock(PlatformTransactionManager.class), mock(DisasterOpenApiClient.class),
            Jackson2ObjectMapperBuilder.json().build(), mock(LegalDistrictCache.class),
            mock(WeatherHourlyCorrelationRollupRepository.class), mock(TranslationService.class),
            mock(LegalDistrictTranslationService.class));

    @Test
    @DisplayName("새 문자를 모두 저장하면 성공이고 저장된 id 를 돌려준다")
    void allSaved_succeeds() {
        givenSaveAllAssignsIds();

        // 호출 : 새 문자 2건이 든 정상 응답을 저장한다
        SaveResult result = service.saveData(response("00", alert(101), alert(102)));

        // id 는 저장소가 sn + 1000 으로 붙인다
        assertThat(result).isEqualTo(new SaveResult(true, List.of(1101L, 1102L)));
    }

    @Test
    @DisplayName("이미 저장된 문자뿐이면 새 문자 0건의 성공이다")
    void nothingNew_succeeds() {
        // 101번은 이미 저장돼 있다
        when(alertRepository.findExistingSn(anyList())).thenReturn(List.of(101L));

        // 호출 : 101번만 든 정상 응답을 저장한다
        SaveResult result = service.saveData(response("00", alert(101)));

        assertThat(result).isEqualTo(new SaveResult(true, List.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"[]", "null", "{\"items\":[]}"})
    @DisplayName("그날 문자가 아직 없어 body 가 비어도 성공이다")
    void emptyBody_succeeds(String body) {
        // 호출 : resultCode 는 정상이고 totalCount 가 0 인 빈 응답을 저장한다
        SaveResult result = service.saveData(responseWithBody("00", 0, body));

        assertThat(result).isEqualTo(new SaveResult(true, List.of()));
    }

    @Test
    @DisplayName("totalCount 가 없는 빈 응답도 성공이다")
    void emptyBodyWithoutTotalCount_succeeds() {
        // 호출 : totalCount 항목 자체가 없는 빈 응답을 저장한다
        SaveResult result = service.saveData("""
                {"header":{"resultMsg":"메시지","resultCode":"00","errorMsg":null},"body":[]}
                """);

        assertThat(result).isEqualTo(new SaveResult(true, List.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "[{\"SN\":\"숫자 아님\"}]",      // 문자가 전부 파싱 실패
            "{\"rows\":[{\"SN\":101}]}",   // 배열도 items 도 아닌 형태
            "\"점검 중\"",                   // 문자열
            "null",
            "[]"})
    @DisplayName("totalCount 는 있는데 읽어낸 문자가 0건이면 실패다")
    void nothingParsedDespiteTotalCount_fails(String body) {
        // 호출 : 문자가 1건 있다고 하지만 읽을 수 없는 응답을 저장한다
        SaveResult result = service.saveData(responseWithBody("00", 1, body));

        assertThat(result).isEqualTo(new SaveResult(false, List.of()));
    }

    @Test
    @DisplayName("API 오류 응답이면 실패다")
    void apiError_fails() {
        // 호출 : 문자가 들어 있어도 resultCode 가 00 이 아닌 응답을 저장한다
        SaveResult result = service.saveData(response("30", alert(101)));

        assertThat(result).isEqualTo(new SaveResult(false, List.of()));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = " ")
    @DisplayName("응답이 없거나 비었으면 실패다")
    void blankResponse_fails(String raw) {
        // 호출 : 응답 없이 저장을 부른다
        assertThat(service.saveData(raw)).isEqualTo(new SaveResult(false, List.of()));
    }

    @Test
    @DisplayName("저장 중 예외가 나면 실패다")
    void databaseError_fails() {
        when(alertRepository.findExistingSn(anyList())).thenThrow(new QueryTimeoutException("DB 응답 없음"));

        // 호출 : 저장된 문자를 조회하다 DB 예외가 난다
        SaveResult result = service.saveData(response("00", alert(101)));

        assertThat(result).isEqualTo(new SaveResult(false, List.of()));
    }

    @Test
    @DisplayName("한 건씩 다시 저장할 때 빠진 문자가 있으면 실패이고 저장된 id 는 돌려준다")
    void partiallySaved_failsWithSavedIds() {
        // 한꺼번에 저장하면 실패 -> 한 건씩 저장, 101번은 성공, 102번은 실패
        when(alertRepository.saveAll(any())).thenThrow(new DataIntegrityViolationException("중복 키"));
        when(alertRepository.save(argThat(alert -> alert != null && alert.getSn() == 101L)))
                .thenAnswer(call -> assignId(call.getArgument(0)));
        when(alertRepository.save(argThat(alert -> alert != null && alert.getSn() == 102L)))
                .thenThrow(new DataIntegrityViolationException("중복 키"));

        // 호출 : 새 문자 2건이 든 정상 응답을 저장한다
        SaveResult result = service.saveData(response("00", alert(101), alert(102)));

        assertThat(result).isEqualTo(new SaveResult(false, List.of(1101L)));
    }

    @Test
    @DisplayName("파싱할 수 없는 응답은 예전처럼 예외를 던진다")
    void unparsableResponse_throws() {
        // 호출 : JSON 이 아닌 응답을 저장한다
        assertThatThrownBy(() -> service.saveData("<html>점검 중</html>")).isInstanceOf(CustomException.class);
    }

    @Test
    @DisplayName("통계 캐시는 새로 저장된 문자가 있을 때만 비운다")
    void evictsStatsCacheOnlyWhenSaved() {
        givenSaveAllAssignsIds();
        ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager();
        DisasterAlertService cached = withCacheEviction(cacheManager);
        Cache summary = cacheManager.getCache(StatsCacheNames.SUMMARY);
        summary.put("key", "집계");

        // 호출 : 문자가 없는 성공 응답, API 오류 응답 -> 캐시 유지
        cached.saveData(response("00"));
        cached.saveData(response("30"));
        assertThat(summary.get("key")).isNotNull();

        // 호출 : 새 문자 1건 저장 -> 캐시 삭제
        cached.saveData(response("00", alert(101)));
        assertThat(summary.get("key")).isNull();
    }

    private DisasterAlertService withCacheEviction(ConcurrentMapCacheManager cacheManager) {
        CacheInterceptor interceptor = new CacheInterceptor();
        interceptor.setCacheOperationSource(new AnnotationCacheOperationSource());
        interceptor.setCacheManager(cacheManager);
        interceptor.afterSingletonsInstantiated();
        ProxyFactory factory = new ProxyFactory(service);
        factory.setProxyTargetClass(true);
        factory.addAdvice(interceptor);
        return (DisasterAlertService) factory.getProxy();
    }

    private void givenSaveAllAssignsIds() {
        when(alertRepository.saveAll(any())).thenAnswer(call -> {
            List<DisasterAlert> alerts = call.getArgument(0);
            alerts.forEach(DisasterAlertServiceSaveResultTest::assignId);
            return alerts;
        });
    }

    private static DisasterAlert assignId(DisasterAlert alert) {
        ReflectionTestUtils.setField(alert, "id", alert.getSn() + 1000);
        return alert;
    }

    private static String response(String resultCode, String... alerts) {
        return responseWithBody(resultCode, alerts.length, "[" + String.join(",", alerts) + "]");
    }

    private static String responseWithBody(String resultCode, int totalCount, String body) {
        return """
                {"header":{"resultMsg":"메시지","resultCode":"%s","errorMsg":null},
                 "numOfRows":1000,"pageNo":1,"totalCount":%d,"body":%s}
                """.formatted(resultCode, totalCount, body);
    }

    private static String alert(long sn) {
        return """
                {"SN":%d,"MSG_CN":"호우 안내입니다.","RCPTN_RGN_NM":"경상북도 경주시",
                 "CRT_DT":"2026/12/26 09:00:00","EMRG_STEP_NM":"안전안내","DST_SE_NM":"호우","MDFCN_YMD":null}
                """.formatted(sn);
    }
}
