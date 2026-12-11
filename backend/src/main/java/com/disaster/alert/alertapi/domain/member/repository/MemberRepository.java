package com.disaster.alert.alertapi.domain.member.repository;

import com.disaster.alert.alertapi.domain.member.model.Member;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MemberRepository extends JpaRepository<Member, Long> {
    List<Member> findAllByIdInAndIsDeletedFalse(Collection<Long> ids);

    Optional<Member> findByEmail(String email);

    Optional<Member> findByEmailAndIsDeletedFalse(String email);

    boolean existsByEmail(String email);

    boolean existsByNickname(String nickname);

    Optional<Member> findByIdAndIsDeletedFalse(Long id);
}