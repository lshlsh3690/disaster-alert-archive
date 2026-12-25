package com.disaster.alert.alertapi.domain.supporter.service;

import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.supporter.repository.SupporterRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class SupporterServiceTest {

    private static final String SECRET = "test-secret";

    private final SupporterRepository repository = mock(SupporterRepository.class);
    private final SupporterService service = new SupporterService(repository, new ObjectMapper());

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "webhookSecret", SECRET);
    }

    private static byte[] event(String type, boolean live, String name, String noteHidden) {
        return """
                {"type":"%s","live_mode":%s,"data":{"id":7,"created_at":1766620800,"supporter_name":"%s",
                "note_hidden":"%s","refunded":"false","supporter_email":"a@b.com"}}"""
                .formatted(type, live, name, noteHidden).getBytes(StandardCharsets.UTF_8);
    }

    private static String sign(byte[] body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(body));
    }

    @ParameterizedTest
    @CsvSource({"donation.created,김후원,김후원,false,false,false", "donation.refunded,김후원,김후원,false,false,true",
            "donation.created,kim@example.com,,false,false,false", "donation.created,김후원,김후원,true,true,false"})
    @DisplayName("후원·환불을 저장하고, 이메일 이름은 익명, 메시지를 숨긴 후원은 숨김으로 둔다")
    void saves(String type, String raw, String saved, String noteHidden, boolean hidden, boolean refunded) throws Exception {
        byte[] body = event(type, true, raw, noteHidden);

        service.receive(body, sign(body));

        verify(repository).upsert(7L, saved, Instant.ofEpochSecond(1766620800), hidden, refunded);
    }

    @ParameterizedTest
    @CsvSource({"donation.created,false", "membership.started,true"})
    @DisplayName("시험 전송과 다른 이벤트는 저장하지 않는다")
    void ignores(String type, boolean live) throws Exception {
        byte[] body = event(type, live, "김후원", "false");

        service.receive(body, sign(body));

        verifyNoInteractions(repository);
    }

    @Test
    @DisplayName("서명이 다르거나 없거나 비밀값이 비면 거절한다")
    void rejectsBadSignature() throws Exception {
        byte[] body = event("donation.created", true, "김후원", "false");
        String signature = sign(body);

        assertThatThrownBy(() -> service.receive(body, "0".repeat(64))).isInstanceOf(CustomException.class);
        assertThatThrownBy(() -> service.receive(body, null)).isInstanceOf(CustomException.class);
        ReflectionTestUtils.setField(service, "webhookSecret", "");
        assertThatThrownBy(() -> service.receive(body, signature)).isInstanceOf(CustomException.class);
        verifyNoInteractions(repository);
    }
}
