package com.disaster.alert.alertapi.domain.supporter.model;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Buy Me a Coffee 웹훅 서명(x-signature-sha256) 검사 규칙. */
public final class BmcSignature {

    private BmcSignature() {
    }

    /**
     * 받은 본문 바이트의 HMAC-SHA256(16진수)이 서명과 같은지 상수 시간으로 비교한다.
     * <p>예: 비밀값이 비었거나 서명이 없으면 → false
     */
    public static boolean matches(byte[] body, String signature, String secret) {
        if (signature == null || secret == null || secret.isBlank()) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] expected = HexFormat.of().formatHex(mac.doFinal(body)).getBytes(StandardCharsets.US_ASCII);
            return MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.US_ASCII));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
