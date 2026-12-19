package com.disaster.alert.alertapi.domain.news.model;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import com.disaster.alert.alertapi.domain.event.model.MissingPersonIdentity;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * LLM 이 뽑은 핵심어를 검색에 쓰기 전에 거른다(FR-004a, FR-011, research R6).
 *
 * <p>사람 이름은 개인 정보 검색이 되고, 지역명·일반어는 검색 범위를 무의미하게 넓힌다.
 * 이름 판정은 클러스터링과 같은 {@link MissingPersonIdentity} 의 "OOO씨" 패턴을 재사용한다(JPA·Spring 없는 순수 클래스).
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class NewsKeywordSanitizer {

    /** 어떤 사건에나 붙는 말 — 검색어로 쓰면 아무 기사나 걸린다. 완전 일치만 뺀다("통제구간"은 구체적이라 둔다). */
    private static final Set<String> GENERIC_WORDS =
            Set.of("안전", "주의", "안내", "통제", "협조", "우회", "발생");

    /** 검색어가 많으면 OR 조건이 넓어져 엉뚱한 기사가 걸린다. */
    private static final int MAX_KEYWORDS = 2;

    /** 걸러 남은 핵심어를 입력 순서대로 최대 2개 돌려준다. 남는 게 없으면 빈 목록(= 핵심어 없음). */
    public static List<String> sanitize(List<String> raw, List<String> regionAliases) {
        return raw.stream()
                .map(String::trim)
                .filter(word -> !word.isEmpty())
                .filter(word -> MissingPersonIdentity.name(word) == null)
                .filter(word -> !regionAliases.contains(word))
                .filter(word -> !GENERIC_WORDS.contains(word))
                .distinct()
                .limit(MAX_KEYWORDS)
                .collect(Collectors.toList());
    }
}
