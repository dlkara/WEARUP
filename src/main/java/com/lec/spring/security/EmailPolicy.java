package com.lec.spring.security;

import java.util.regex.Pattern;

// - 회원과 브랜드의 이메일에 같은 기준 적용. co.kr처럼 점이 여러 개인 주소도 허용
public final class EmailPolicy {
    private static final int MAX_LENGTH = 100;
    private static final Pattern FORMAT = Pattern.compile("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9\\-]+(\\.[A-Za-z0-9\\-]+)*\\.[A-Za-z]{2,}");

    private EmailPolicy() { }

    // - 사용할 수 없는 이유를 반환하고, 비어 있거나 사용할 수 있으면 null 반환
    public static String rejectReason(String email) {
        if (email == null || email.isBlank()) return null;
        return email.length() <= MAX_LENGTH && FORMAT.matcher(email.strip()).matches() ? null : "이메일 형식이 아닙니다.";
    }

    public static String normalize(String email) {
        return email == null || email.isBlank() ? null : email.strip();
    }
}
