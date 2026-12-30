package com.lec.spring;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.List;

@SpringBootTest
class WearupApplicationTests {

    // - 환경 변수와 DB 없이도 실행되도록 시작에 필요한 값만 채움
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:mysql://localhost:3306/unused");
        registry.add("spring.datasource.username", () -> "test");
        registry.add("spring.datasource.password", () -> "test");
        for (String provider : List.of("naver", "kakao")) {
            String prefix = "spring.security.oauth2.client.registration." + provider + ".";
            registry.add(prefix + "client-id", () -> "test");
            registry.add(prefix + "client-secret", () -> "test");
            registry.add(prefix + "client-authentication-method", () -> "client_secret_post");
            registry.add(prefix + "authorization-grant-type", () -> "authorization_code");
            registry.add(prefix + "redirect-uri", () -> "http://localhost/login/oauth2/code/" + provider);
            registry.add(prefix + "scope", () -> "name");
            registry.add(prefix + "client-name", () -> provider);
        }
    }

    @Test
    void contextLoads() {
        // 컨텍스트 로드만 검증
    }

}
