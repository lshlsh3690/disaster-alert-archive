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

    @Query("SELECT COUNT(r) > 0 FROM RefreshToken r WHERE r.email = :email AND r.tokenHash = :tokenHash AND r.expiresAt > :now")
    boolean existsValid(@Param("email") String email, @Param("tokenHash") String tokenHash,
                        @Param("now") LocalDateTime now);

    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM RefreshToken r WHERE r.email = :email")
    int deleteByEmail(@Param("email") String email);

    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM RefreshToken r WHERE r.expiresAt <= :now")
    int deleteExpired(@Param("now") LocalDateTime now);
}
