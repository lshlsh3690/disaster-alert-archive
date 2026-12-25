package com.disaster.alert.alertapi.domain.news.model;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 출처가 준 기사에서 제목 조건(지역 별칭 그리고 핵심어)·기간·중복·건수 제한을 적용한다(FR-001, FR-003a, FR-004).
 *
 * <p>출처 검색은 느슨해 같은 지역의 다른 소식이나 한참 뒤 기사가 섞여 오므로 호출한 쪽이 다시 거른다.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class NewsTitleFilter {

    private static final List<String> REGION_SUFFIXES = List.of(
            "시", "군", "구", "도", "읍", "면", "동", "서", "에", "은", "는", "이", "가", "의", "와", "과", "로", "만",
            "권", "지역", "일대", "남부", "북부", "중부");

    /** 출처가 준 순서를 유지하며 조건을 만족하는 기사만 최대 {@code max} 건 돌려준다. */
    public static List<NewsItem> filter(List<NewsItem> items, NewsRegionName region,
                                        List<String> keywords, NewsPeriod period, int max) {
        // 링크로 중복을 판정한다 — 같은 기사가 여러 검색어에 걸려 두 번 올 수 있다.
        // 제목·기간 조건을 통과한 기사만 링크를 기록해야 탈락한 기사가 같은 링크의 통과본을 막지 않는다
        Set<String> seenUrls = new HashSet<>();
        return items.stream()
                .filter(item -> matchesRegion(item.title(), region))
                // 핵심어는 지명이 아니라 "집중호우"·"대형산불"처럼 다른 한글 단어에 그대로 붙어 쓰이는 게
                // 흔하다 — 경계 검사를 걸면 그런 정상 표기까지 탈락한다(code-reviewer 재검토로 발견된 회귀),
                // 그래서 핵심어는 순수 부분 문자열로만 본다.
                .filter(item -> keywords.stream().anyMatch(keyword -> containsKeyword(item.title(), keyword)))
                .filter(item -> period.includes(item.publishedAt()))
                .filter(NewsTitleFilter::fitsColumns)
                .filter(item -> seenUrls.add(item.url()))
                .limit(max)
                .collect(Collectors.toList());
    }

    /** 제목에 이 지역이 나온 기사가 하나라도 있는가. 없으면 핵심어와 무관하게 남을 기사가 없다. */
    public static boolean mentionsRegion(List<NewsItem> items, NewsRegionName region) {
        return items.stream().anyMatch(item -> matchesRegion(item.title(), region));
    }

    /** 열 길이를 넘는 기사 하나가 저장 전체를 실패시키지 않게 뺀다. 링크는 자르면 깨지므로 자르지 않는다. */
    private static boolean fitsColumns(NewsItem item) {
        return item.url().length() <= EventNewsArticle.URL_LENGTH
                && item.title().length() <= EventNewsArticle.TITLE_LENGTH
                && (item.press() == null || item.press().length() <= EventNewsArticle.PRESS_LENGTH);
    }

    private static boolean matchesRegion(String title, NewsRegionName region) {
        return containsRegionName(title, region.aliases())
                // 여러 시도에 있는 시군구는 시도 이름도 있어야 한다 — 다른 도시의 같은 이름 기사를 막는다
                && (region.requiredAliases().isEmpty() || containsRegionName(title, region.requiredAliases()))
                // 동명이지만 확실히 다른 지역(경기 광주시 등)이 제목에 있으면 버린다 — 경계 검사로는
                // "광주"/"광주시" 자체를 구분할 수 없어 공존 단어로 거른다
                && !containsAnySubstring(title, region.excludedAliases());
    }

    private static boolean containsAnySubstring(String title, List<String> words) {
        return words.stream().anyMatch(title::contains);
    }

    /** "불" 같은 한 글자는 "산불"·"불법"에 붙어 있으면 다른 말이라 앞뒤가 한글이 아닐 때만 인정한다. */
    private static boolean containsKeyword(String title, String keyword) {
        if (keyword.length() > 1) {
            return title.contains(keyword);
        }
        for (int i = title.indexOf(keyword); i >= 0; i = title.indexOf(keyword, i + 1)) {
            boolean startsWord = i == 0 || !isHangul(title.charAt(i - 1));
            boolean endsWord = i + 1 == title.length() || !isHangul(title.charAt(i + 1));
            if (startsWord && endsWord) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsRegionName(String title, List<String> words) {
        return words.stream().anyMatch(word -> containsAsWord(title, word));
    }

    /**
     * 부분 문자열이 아니라 "독립된 이름"으로 포함되는지 본다. 예: "서구"는 "대구 서구 화재"에서는
     * 인정하지만 "대구 달서구 화재"에서는 "달서구" 뒤쪽에 붙어 있을 뿐이므로 인정하지 않는다 — 앞 글자가
     * 한글이면 더 큰 지명의 일부일 수 있어서다. 같은 단어가 제목에 여러 번 나오면 다음 위치도 본다.
     * 지명에만 쓴다 — 핵심어는 {@link #containsAnySubstring}을 쓴다(위 주석 참고).
     */
    private static boolean containsAsWord(String title, String word) {
        int from = 0;
        while (true) {
            int idx = title.indexOf(word, from);
            if (idx < 0) {
                return false;
            }
            if ((idx == 0 || !isHangul(title.charAt(idx - 1))) && endsAsRegion(title, idx + word.length())) {
                return true;
            }
            from = idx + 1;
        }
    }

    // 지역명 뒤에 한글이 붙으면 조사나 행정 단위일 때만 같은 지역이다. "서울랜드" 는 서울이 아니다
    private static boolean endsAsRegion(String title, int end) {
        return end >= title.length() || !isHangul(title.charAt(end))
                || REGION_SUFFIXES.stream().anyMatch(suffix -> title.startsWith(suffix, end));
    }

    private static boolean isHangul(char c) {
        return c >= 0xAC00 && c <= 0xD7A3;
    }
}
