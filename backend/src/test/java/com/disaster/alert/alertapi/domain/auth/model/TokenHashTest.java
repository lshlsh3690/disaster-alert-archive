package com.disaster.alert.alertapi.domain.auth.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TokenHashTest {

    @Test
    void 알려진_입력의_SHA256_16진수를_돌려준다() {
        assertThat(TokenHash.of("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void 같은_토큰은_같은_해시이고_다른_토큰은_다른_해시다() {
        assertThat(TokenHash.of("token-a")).isEqualTo(TokenHash.of("token-a"));
        assertThat(TokenHash.of("token-a")).isNotEqualTo(TokenHash.of("token-b"));
    }

    @Test
    void 해시는_64자이고_원문을_담지_않는다() {
        String token = "header.payload.signature";

        String hash = TokenHash.of(token);

        assertThat(hash).hasSize(64).doesNotContain("payload");
    }
}
