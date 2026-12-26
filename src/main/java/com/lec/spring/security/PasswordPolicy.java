package com.lec.spring.security;

import java.nio.charset.StandardCharsets;

// - 회원과 브랜드의 가입·비밀번호 변경에 같은 기준 적용
public final class PasswordPolicy {
    public static final int MIN_LENGTH = 8;
    // - BCrypt가 처리할 수 있는 최대 길이
    private static final int MAX_BYTES = 72;

    private PasswordPolicy() { }

    // - 사용할 수 없는 이유를 반환하고, 사용할 수 있으면 null 반환
    public static String rejectReason(String password) {
        if (password == null || password.isBlank()) return "비밀번호는 필수입니다.";
        if (password.length() < MIN_LENGTH) return "비밀번호는 8자 이상이어야 합니다.";
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) return "비밀번호가 너무 깁니다.";
        return null;
    }
}
