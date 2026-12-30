package com.lec.spring.domain;

// - 검색어의 앞뒤 공백을 빼고 길이 제한. 비어 있으면 null을 반환해 전체 조회
public final class SearchKeyword {
    private static final int MAX_LENGTH = 50;

    private SearchKeyword() { }

    public static String of(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String keyword = raw.strip();
        return keyword.length() > MAX_LENGTH ? keyword.substring(0, MAX_LENGTH) : keyword;
    }
}
