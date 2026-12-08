package com.disaster.alert.alertapi.domain.auth.repository;

import com.disaster.alert.alertapi.domain.auth.model.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, String> {

    // 같은 이메일의 로그인·재발급이 동시에 와도 한 행으로 수렴하게 단일 문장으로 쓴다.
    @Modifying(clearAutomatically = true)
    @Query(value = "INSERT INTO refresh_token (email, token_hash, expires_at) VALUES (:email, :tokenHash, :expiresAt) "
            + "ON CONFLICT (email) DO UPDATE SET token_hash = EXCLUDED.token_hash, expires_at = EXCLUDED.expires_at",
            nativeQuery = true)
    void upsert(@Param("email") String email, @Param("tokenHash") String tokenHash,
                @Param("expiresAt") LocalDateTime expiresAt);

    // 비교와 교체를 한 문장으로 해야 같은 토큰의 동시 재발급 중 하나만 성공한다.
    @Modifying(clearAutomatically = true)
    @Query("UPDATE RefreshToken r SET r.tokenHash = :newHash, r.expiresAt = :expiresAt "
            + "WHERE r.email = :email AND r.tokenHash = :currentHash AND r.expiresAt > :now")
    int replace(@Param("email") String email, @Param("currentHash") String currentHash,
                @Param("newHash") String newHash, @Param("expiresAt") LocalDateTime expiresAt,
                @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM RefreshToken r WHERE r.email = :email")
    int deleteByEmail(@Param("email") String email);

    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM RefreshToken r WHERE r.expiresAt <= :now")
    int deleteExpired(@Param("now") LocalDateTime now);
}
