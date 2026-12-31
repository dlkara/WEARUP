package com.lec.spring.phase6;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * - 6단계 테스트의 공통 준비
 * - 테스트마다 모든 테이블을 지우고 다시 만들므로 이름이 wearup_verify인 DB만 허용
 */
@EnabledIfEnvironmentVariable(named = "WEARUP_VERIFY_DB_URL", matches = "jdbc:mysql://(localhost|127\\.0\\.0\\.1)(:\\d+)?/wearup_verify([?].*)?")
@SpringBootTest
@AutoConfigureMockMvc
abstract class Phase6Test {
    static final String HASH = new BCryptPasswordEncoder(4).encode("pw");
    static final Path UPLOAD = tempDirectory();

    private static Path tempDirectory() {
        try { return Files.createTempDirectory("wearup-phase6"); } catch (IOException ex) { throw new IllegalStateException(ex); }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("WEARUP_VERIFY_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("WEARUP_VERIFY_DB_USER", "root"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("WEARUP_VERIFY_DB_PASSWORD", ""));
        for (String kind : List.of("post", "item", "brand")) registry.add("app.upload.path." + kind, () -> UPLOAD.resolve(kind).toString());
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

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;

    // - 회원 1=admin, 2=alice, 3=bob / 브랜드 1=brand1, 2=brand2(승인 대기) / 상품 1~3은 brand1 소유
    @BeforeEach void seed() {
        new ResourceDatabasePopulator(new FileSystemResource("ERD/wearup_ddl.sql")).execute(db.getDataSource());
        db.update("INSERT INTO Authority(id, grade) VALUES (1,'USER'),(2,'BRAND'),(3,'ADMIN')");
        db.update("INSERT INTO Plan(id, type, price, count) VALUES (1,'SILVER',50000,3)");
        db.update("INSERT INTO User(id, auth_id, username, password, name, email) VALUES (1,3,'admin',?,'관리자','admin@example.com'),"
                + "(2,1,'alice',?,'앨리스','alice@example.com'),(3,1,'bob',?,'밥','bob@example.com')", HASH, HASH, HASH);
        db.update("UPDATE User SET plan_id=1, status_plan='ACTIVE', paid_at=NOW() WHERE id > 1");
        db.update("INSERT INTO Brand(id, auth_id, name, username, password, phone_num, approval) VALUES (1,2,'데일리','brand1',?,'02','APPROVED'),(2,2,'대기','brand2',?,'02','PENDING')", HASH, HASH);
        db.update("INSERT INTO Item(id, brand_id, name, category, item_status) VALUES (1,1,'옥스퍼드 셔츠','상의','A'),(2,1,'린넨 Shirt','상의','A'),(3,1,'50% 울 코트','아우터','A')");
    }

    String loginUrl(String username, String password) throws Exception {
        return URLDecoder.decode(mvc.perform(post("/login").with(csrf()).with(request -> { request.setRemoteAddr("10.6." + new Random().nextInt(250) + "." + new Random().nextInt(250)); return request; })
                .param("username", username).param("password", password)).andReturn().getResponse().getRedirectedUrl(), StandardCharsets.UTF_8);
    }
    MockHttpSession login(String username) throws Exception {
        var result = mvc.perform(post("/login").with(csrf()).param("username", username).param("password", "pw")).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).as("login " + username).doesNotContain("error");
        return (MockHttpSession) result.getRequest().getSession();
    }
    int num(String sql, Object... args) { return db.queryForObject(sql, Integer.class, args); }
    String text(String sql, Object... args) { return db.queryForObject(sql, String.class, args); }
}
