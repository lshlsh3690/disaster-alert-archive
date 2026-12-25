package com.disaster.alert.alertapi.domain.supporter.service;

import com.disaster.alert.alertapi.domain.common.exception.CustomException;
import com.disaster.alert.alertapi.domain.common.exception.ErrorCode;
import com.disaster.alert.alertapi.domain.supporter.dto.SupporterDtos;
import com.disaster.alert.alertapi.domain.supporter.model.BmcSignature;
import com.disaster.alert.alertapi.domain.supporter.model.SupporterName;
import com.disaster.alert.alertapi.domain.supporter.repository.SupporterRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class SupporterService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final String REFUNDED = "donation.refunded";
    private static final Set<String> HANDLED = Set.of("donation.created", REFUNDED);

    private final SupporterRepository supporterRepository;
    private final ObjectMapper objectMapper;

    @Value("${bmc.webhook-secret:}")
    private String webhookSecret;

    /**
     * 서명을 확인한 뒤 실제 결제의 후원·환불만 저장한다. 다른 이벤트와 대시보드 시험 전송은 받고 버린다.
     * <p>예: live_mode=false → 저장하지 않고 정상 응답
     */
    @Transactional
    public void receive(byte[] body, String signature) {
        if (!BmcSignature.matches(body, signature, webhookSecret)) {
            // 비밀값이 없으면 모든 후원을 놓치고 BMC 가 웹훅을 끄므로 사람이 조치해야 한다
            if (webhookSecret.isBlank()) log.error("[supporter] BMC_WEBHOOK_SECRET 이 없어 웹훅을 거절함");
            else log.warn("[supporter] 웹훅 서명이 맞지 않음");
            throw new CustomException(ErrorCode.WEBHOOK_SIGNATURE_INVALID);
        }
        JsonNode event = parse(body);
        if (event == null) return;
        String type = event.path("type").asText();
        if (!event.path("live_mode").asBoolean() || !HANDLED.contains(type)) {
            log.info("[supporter] 저장하지 않는 웹훅: type={}, live_mode={}", type, event.path("live_mode").asBoolean());
            return;
        }
        save(event.path("data"), REFUNDED.equals(type));
    }

    public SupporterDtos.ListResponse getPublicSupporters() {
        return new SupporterDtos.ListResponse(
                supporterRepository.findByHiddenFalseAndRefundedFalseOrderBySupportedAtDesc().stream()
                        .map(s -> new SupporterDtos.ListResponse.Item(
                                s.getName(), s.getSupportedAt().atZone(KST).toLocalDate()))
                        .toList());
    }

    private void save(JsonNode data, boolean refundEvent) {
        long paymentId = data.path("id").asLong();
        long createdAt = data.path("created_at").asLong();
        if (paymentId <= 0 || createdAt <= 0) {
            logInvalidPayload();
            return;
        }
        // 공개 여부를 따로 주지 않아, 메시지를 숨긴 후원은 이름도 올리지 않는다
        boolean hidden = !"false".equals(data.path("note_hidden").asText());
        boolean refunded = refundEvent || "true".equals(data.path("refunded").asText());
        supporterRepository.upsert(paymentId, SupporterName.toPublic(data.path("supporter_name").asText(null)),
                Instant.ofEpochSecond(createdAt), hidden, refunded);
    }

    private JsonNode parse(byte[] body) {
        try {
            return objectMapper.readTree(body);
        } catch (IOException e) {
            logInvalidPayload();
            return null;
        }
    }

    /**
     * 서명은 맞는데 형식이 다르면 다시 보내도 같으므로, 실패 응답으로 웹훅이 꺼지게 하지 않고 로그만 남긴다.
     * <p>본문은 개인정보가 있어 남기지 않는다.
     */
    private void logInvalidPayload() {
        log.error("[supporter] 서명은 맞지만 웹훅 본문 형식이 예상과 다름. 이 후원은 저장되지 않음");
    }
}
