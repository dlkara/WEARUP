package com.lec.spring.security;

import com.lec.spring.repository.BrandRepository;
import com.lec.spring.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

/**
 * - 회원과 브랜드는 같은 로그인 폼을 쓰므로 아이디를 함께 검사
 * - 소셜 계정이 쓰는 접두사는 일반 가입에서 사용 금지
 */
@Component
@RequiredArgsConstructor
public class UsernamePolicy {
    private static final List<String> RESERVED_PREFIXES = List.of("kakao_", "naver_", "google_");

    private final UserRepository userRepository;
    private final BrandRepository brandRepository;

    public boolean isTaken(String username) {
        return userRepository.findByUsername(username) != null
                || brandRepository.findByUsername(username) != null;
    }

    // - 가입할 수 없는 이유를 반환하고, 사용할 수 있으면 null 반환
    public String rejectReason(String username) {
        if (username == null || username.isBlank()) return "아이디는 필수입니다.";
        String normalized = username.strip().toLowerCase(Locale.ROOT);
        if (RESERVED_PREFIXES.stream().anyMatch(normalized::startsWith)) {
            return "사용할 수 없는 아이디입니다.";
        }
        return isTaken(username) ? "이미 존재하는 아이디입니다." : null;
    }
}
