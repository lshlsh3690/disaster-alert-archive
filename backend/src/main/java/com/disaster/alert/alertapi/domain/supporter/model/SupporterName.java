package com.disaster.alert.alertapi.domain.supporter.model;

import java.util.regex.Pattern;

/** 공개 목록에 보여도 되는 이름을 정하는 규칙. */
public final class SupporterName {

    private static final int MAX_LENGTH = 100;

    /** 이메일로 보이는 조각. <p>예: "kim@example.com" → 일치 */
    private static final Pattern EMAIL = Pattern.compile("\\S@\\S");

    private SupporterName() {
    }

    /**
     * 이름이 비었거나 이메일이 들어 있으면 익명(null)으로 바꾸고, 긴 이름은 100자로 자른다.
     * <p>예: "  김후원 " → "김후원", "kim@example.com" → null
     */
    public static String toPublic(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty() || EMAIL.matcher(name).find()) return null;
        return name.codePointCount(0, name.length()) <= MAX_LENGTH
                ? name
                : name.substring(0, name.offsetByCodePoints(0, MAX_LENGTH));
    }
}
