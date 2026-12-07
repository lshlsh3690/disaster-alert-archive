package com.disaster.alert.alertapi.domain.auth.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** 토큰 원문 대신 DB에 저장할 해시를 만든다. DB가 유출돼도 토큰으로 쓸 수 없게 한다. */
public final class TokenHash {

    private TokenHash() {
    }

    /**
     * 토큰의 SHA-256 해시를 소문자 16진수 64자로 만든다.
     * <p>예: "abc" → "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
     */
    public static String of(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 을 지원하지 않는 JVM 입니다.", e); // 모든 JVM 이 SHA-256 을 제공한다
        }
    }
}
