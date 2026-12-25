package com.disaster.alert.alertapi.domain.supporter.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 후원 한 건. 쓰기는 {@code SupporterRepository#upsert} 만 쓴다. */
@Entity
@Table(name = "supporter")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Supporter {

    @Id
    private Long paymentId;

    private String name;

    @Column(nullable = false)
    private Instant supportedAt;

    @Column(nullable = false)
    private boolean hidden;

    @Column(nullable = false)
    private boolean refunded;
}
