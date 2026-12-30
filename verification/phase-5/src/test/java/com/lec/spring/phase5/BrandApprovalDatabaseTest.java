package com.lec.spring.phase5;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * - 브랜드 가입 승인과 데모 결제·환급 표시를 실제 MySQL에서 확인
 * - 테스트마다 모든 테이블을 지우고 다시 만들므로 이름이 wearup_verify인 DB만 허용
 */
@EnabledIfEnvironmentVariable(named = "WEARUP_VERIFY_DB_URL", matches = "jdbc:mysql://(localhost|127\\.0\\.0\\.1)(:\\d+)?/wearup_verify([?].*)?")
@SpringBootTest
@AutoConfigureMockMvc
class BrandApprovalDatabaseTest {
    private static final String HASH = new BCryptPasswordEncoder(4).encode("pw");
    private static Path upload;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        upload = Files.createTempDirectory("wearup-phase5");
        registry.add("spring.datasource.url", () -> System.getenv("WEARUP_VERIFY_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("WEARUP_VERIFY_DB_USER", "root"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("WEARUP_VERIFY_DB_PASSWORD", ""));
        registry.add("app.upload.path.brand", () -> upload.toString());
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

    @BeforeEach void seed() {
        new ResourceDatabasePopulator(new FileSystemResource("ERD/wearup_ddl.sql")).execute(db.getDataSource());
        db.update("INSERT INTO Authority(id, grade) VALUES (1,'USER'),(2,'BRAND'),(3,'ADMIN')");
        db.update("INSERT INTO Plan(id, type, price, count) VALUES (1,'SILVER',50000,3),(2,'GOLD',70000,5)");
        for (int i = 1; i <= 6; i++) {
            db.update("INSERT INTO User(id, auth_id, username, password, name) VALUES (?,?,?,?,'이름')", i, i == 1 ? 3 : 1, i == 1 ? "admin" : "user" + i, HASH);
        }
        db.update("INSERT INTO Brand(id, auth_id, name, username, password, phone_num, approval) VALUES (1,2,'B1','brand1',?,'02','APPROVED')", HASH);
        for (int i = 1; i <= 6; i++) db.update("INSERT INTO Item(id, brand_id, name, category, item_status) VALUES (?,1,?,'상의','A')", i, "셔츠" + i);
        db.update("UPDATE User SET plan_id=1, status_plan='ACTIVE', paid_at=NOW() WHERE id > 1");
    }
    @AfterAll static void cleanup() throws Exception {
        try (var files = Files.walk(upload)) { files.sorted(Comparator.reverseOrder()).forEach(f -> f.toFile().delete()); }
    }

    private MockHttpSession login(String username) throws Exception {
        var result = mvc.perform(post("/login").with(csrf()).param("username", username).param("password", "pw")).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).doesNotContain("error");
        return (MockHttpSession) result.getRequest().getSession();
    }
    private int num(String sql, Object... args) { return db.queryForObject(sql, Integer.class, args); }

    private String approval() { return db.queryForObject("SELECT approval FROM Brand WHERE username='newbrand'", String.class); }

    // - 가입 폼에 승인 상태를 끼워 넣어도 무시해야 함
    private void signup() throws Exception {
        var flash = mvc.perform(multipart("/register/brand").file(new MockMultipartFile("logo", new byte[0])).with(csrf())
                .param("username", "newbrand").param("name", "새브랜드").param("phoneNum", "02").param("password", "password1").param("rePassword", "password1")
                .param("approval", "APPROVED").param("isActived", "true")).andExpect(redirectedUrl("/register/registerOk")).andReturn().getFlashMap();
        // - 스크립트 안의 한글은 이스케이프되어 출력되므로 화면이 아니라 전달값으로 확인
        assertThat(flash.get("message").toString()).contains("관리자가 승인하면");
        mvc.perform(get("/register/registerOk").flashAttrs(flash)).andExpect(content().string(not(containsString("history.back"))));
        assertThat(approval()).isEqualTo("PENDING");
    }
    private String loginResult() throws Exception {
        String url = mvc.perform(post("/login").with(csrf()).param("username", "newbrand").param("password", "password1")).andReturn().getResponse().getRedirectedUrl();
        return java.net.URLDecoder.decode(url, "UTF-8");
    }

    @Test void brandCanLoginOnlyAfterApproval() throws Exception {
        signup();
        assertThat(loginResult()).contains("관리자 승인을 기다리는");
        MockHttpSession admin = login("admin");
        int id = num("SELECT id FROM Brand WHERE username='newbrand'");
        mvc.perform(get("/admin/brands").session(admin)).andExpect(content().string(allOf(containsString("새브랜드"), containsString("/admin/brands/" + id + "/approve"),
                not(containsString("/admin/brands/1/approve")), not(containsString("/admin/brands/1/reject")))));

        mvc.perform(post("/admin/brands/{id}/reject", id).with(csrf()).session(admin)).andExpect(redirectedUrl("/admin/brands"));
        assertThat(loginResult()).contains("반려된");
        // - 잘못 반려한 브랜드는 다시 승인할 수 있음
        mvc.perform(post("/admin/brands/{id}/approve", id).with(csrf()).session(admin)).andExpect(redirectedUrl("/admin/brands"));
        assertThat(loginResult()).isEqualTo("/brand/list");
        // - 이미 승인한 브랜드는 뒤늦은 반려로 바뀌지 않음
        mvc.perform(post("/admin/brands/{id}/reject", id).with(csrf()).session(admin)).andExpect(status().isConflict());
        mvc.perform(post("/admin/brands/{id}/approve", 999).with(csrf()).session(admin)).andExpect(status().isConflict());
        assertThat(approval()).isEqualTo("APPROVED");
    }

    @Test void onlyAdminCanApprove() throws Exception {
        signup();
        int id = num("SELECT id FROM Brand WHERE username='newbrand'");
        for (String name : List.of("user2", "brand1")) {
            MockHttpSession session = login(name);
            mvc.perform(get("/admin/brands").session(session)).andExpect(status().isForbidden());
            mvc.perform(post("/admin/brands/{id}/approve", id).with(csrf()).session(session)).andExpect(status().isForbidden());
        }
        mvc.perform(post("/admin/brands/{id}/approve", id).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(approval()).isEqualTo("PENDING");
    }

    @Test void withdrawnBrandCannotBeApproved() throws Exception {
        signup();
        db.update("UPDATE Brand SET is_actived=false WHERE username='newbrand'");
        MockHttpSession admin = login("admin");
        mvc.perform(get("/admin/brands").session(admin)).andExpect(content().string(not(containsString("새브랜드"))));
        mvc.perform(post("/admin/brands/{id}/approve", num("SELECT id FROM Brand WHERE username='newbrand'")).with(csrf()).session(admin)).andExpect(status().isConflict());
        assertThat(loginResult()).contains("탈퇴한");
    }

    @Test void paymentIsShownAsDemo() throws Exception {
        db.update("UPDATE User SET plan_id=NULL, status_plan='INACTIVE', paid_at=NULL WHERE id=2");
        mvc.perform(get("/user/payment").session(login("user2"))).andExpect(content().string(allOf(containsString("실제로 결제되지 않으며"), not(containsString("무이자")))));
        mvc.perform(get("/admin/sales").session(login("admin"))).andExpect(content().string(containsString("데모 결제 기준")));
    }

    @Test void migrationKeepsExistingBrandsActive() {
        db.execute("ALTER TABLE Brand DROP COLUMN approval");
        db.execute("ALTER TABLE RefundRequest ADD COLUMN bank_name VARCHAR(30), ADD COLUMN holder VARCHAR(30), ADD COLUMN account_number VARCHAR(30)");
        db.update("INSERT INTO RefundRequest(user_id, amount, bank_name, holder, account_number) VALUES (2,10000,'b','h','1-2')");
        new ResourceDatabasePopulator(new FileSystemResource("ERD/migration/phase5_rules.sql")).execute(db.getDataSource());
        assertThat(db.queryForObject("SELECT approval FROM Brand WHERE id=1", String.class)).isEqualTo("APPROVED");
        db.update("INSERT INTO Brand(auth_id, name, username, password, phone_num) VALUES (2,'n','newbrand','x','02')");
        assertThat(approval()).isEqualTo("PENDING");
        // - 환급 신청은 남기고 계좌 정보만 삭제
        assertThat(db.queryForMap("SELECT * FROM RefundRequest")).containsEntry("amount", 10000).doesNotContainKeys("bank_name", "holder", "account_number");
    }

    @Test void refundIsDemoAndAsksForNoAccount() throws Exception {
        db.update("UPDATE User SET point = 10000 WHERE id=2");
        MockHttpSession user = login("user2");
        mvc.perform(get("/user/mypage/point").session(user)).andExpect(content().string(allOf(containsString("실제로 지급되지는 않으며"),
                not(containsString("name=\"bankName\"")), not(containsString("name=\"holder\"")), not(containsString("name=\"accountNumber\"")))));
        var flash = mvc.perform(post("/user/mypage/point").with(csrf()).session(user).param("amount", "10000")).andReturn().getFlashMap();
        assertThat(flash.get("success").toString()).contains("실제로 지급되지 않습니다");
        assertThat(num("SELECT point FROM User WHERE id=2")).isZero();
        mvc.perform(get("/admin/refunds").session(login("admin"))).andExpect(content().string(allOf(containsString("(데모)"), containsString("user2"), not(containsString("계좌번호")))));
    }
}
