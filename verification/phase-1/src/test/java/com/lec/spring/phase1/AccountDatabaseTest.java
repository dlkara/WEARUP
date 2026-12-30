package com.lec.spring.phase1;

import com.lec.spring.config.PrincipalUserDetails;
import com.lec.spring.config.oauth.PrincipalOauth2UserService;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * - 전체 애플리케이션과 실제 MySQL로 로그인부터 변경까지 확인
 * - 테스트마다 모든 테이블을 지우고 다시 만들므로 이름이 wearup_verify인 DB만 허용
 */
@EnabledIfEnvironmentVariable(named = "WEARUP_VERIFY_DB_URL", matches = "jdbc:mysql://(localhost|127\\.0\\.0\\.1)(:\\d+)?/wearup_verify([?].*)?")
@SpringBootTest
@AutoConfigureMockMvc
class AccountDatabaseTest {
    // - 정상 화면처럼 모든 요청에 CSRF 토큰 추가. 토큰이 없는 요청은 3단계 테스트에서 확인
    @org.springframework.boot.test.context.TestConfiguration
    static class Csrf {
        @org.springframework.context.annotation.Bean
        org.springframework.boot.webmvc.test.autoconfigure.MockMvcBuilderCustomizer csrfToken() {
            return builder -> builder.defaultRequest(get("/").with(
                    org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf()));
        }
    }

    private static final String HASH = new BCryptPasswordEncoder(4).encode("pw");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("WEARUP_VERIFY_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("WEARUP_VERIFY_DB_USER", "root"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("WEARUP_VERIFY_DB_PASSWORD", ""));
        for (String provider : new String[]{"naver", "kakao"}) {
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
    @Autowired PrincipalOauth2UserService oauth;

    @BeforeEach void seed() {
        new ResourceDatabasePopulator(new FileSystemResource("ERD/wearup_ddl.sql")).execute(db.getDataSource());
        db.execute("SET FOREIGN_KEY_CHECKS = 1");
        db.update("INSERT INTO Authority(id, grade) VALUES (1,'USER'),(2,'BRAND'),(3,'ADMIN')");
        db.update("INSERT INTO User(id, auth_id, username, password, name) VALUES (1,3,'admin',?,'관리자'),(2,1,'alice',?,'앨리스'),(3,1,'bob',?,'밥')",
                HASH, HASH, HASH);
        db.update("INSERT INTO User(id, auth_id, username, password, name, provider, provider_id) VALUES (4,1,'kakao_777',?,'소셜','kakao','777')", HASH);
        db.update("INSERT INTO Brand(id, auth_id, name, username, password, phone_num, approval) VALUES (1,2,'B1','brand1',?,'02','APPROVED'),(2,2,'B2','brand2',?,'02','APPROVED')", HASH, HASH);
        db.update("INSERT INTO Post(id, user_id, content, items) VALUES (1,2,'c','i')");
        db.update("INSERT INTO Comment(id, user_id, post_id, content) VALUES (1,2,1,'앨리스 댓글')");
        db.update("INSERT INTO Item(id, brand_id, name, category, item_status, is_available) VALUES (1,1,'I1','top','A',false)");
        db.update("INSERT INTO Rental(id, user_id, item_id, return_due_at, status, returned_at) VALUES (1,2,1,NOW(),'RETURNED',NOW()),(2,3,1,NOW(),'OVERDUE',NULL)");
        db.update("INSERT INTO BrandAttachment(id, brand_id, sourcename, filename) VALUES (1,1,'verify-missing.png','verify-missing.png')");
    }

    private MockHttpSession login(String username) throws Exception { return login(username, "pw"); }
    private MockHttpSession login(String username, String password) throws Exception {
        var result = mvc.perform(post("/login").param("username", username).param("password", password)).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).as("login " + username).doesNotContain("error");
        return (MockHttpSession) result.getRequest().getSession();
    }
    private void loginFails(String username, String password) throws Exception {
        mvc.perform(post("/login").param("username", username).param("password", password))
                .andExpect(redirectedUrlPattern("/login?error=true*"));
    }
    private <T> T one(String sql, Class<T> type) { return db.queryForObject(sql, type); }
    private PrincipalUserDetails kakao(long id) {
        return ReflectionTestUtils.invokeMethod(oauth, "login", "kakao",
                Map.<String, Object>of("id", id, "properties", Map.of("nickname", "길동")));
    }

    // ---- C1

    @Test void profileUpdateIgnoresForgedIdAndUpdatesOnlySelf() throws Exception {
        mvc.perform(post("/user/mypage/update").session(login("alice")).param("id", "1").param("username", "admin")
                        .param("authId", "3").param("name", "새이름").param("currentPassword", "pw")
                        .param("password", "newpassword").param("rePassword", "newpassword"))
                .andExpect(redirectedUrl("/user/mypage/detail"));
        assertThat(one("SELECT password FROM User WHERE id=1", String.class)).isEqualTo(HASH);
        assertThat(one("SELECT CONCAT(username,'/',name,'/',auth_id) FROM User WHERE id=2", String.class)).isEqualTo("alice/새이름/1");
        assertThat(new BCryptPasswordEncoder().matches("newpassword", one("SELECT password FROM User WHERE id=2", String.class))).isTrue();
        login("admin");
        loginFails("alice", "pw");
    }

    @Test void profileFormsRenderAndErrorKeepsOwnUsername() throws Exception {
        MockHttpSession alice = login("alice");
        mvc.perform(get("/user/mypage/update").session(alice)).andExpect(status().isOk())
                .andExpect(content().string(allOf(containsString("value=\"alice\""), containsString("name=\"password\""),
                        not(containsString("name=\"id\"")), not(containsString(HASH)))));
        mvc.perform(post("/user/mypage/update").session(alice).param("username", "admin").param("name", "").param("rePassword", "x"))
                .andExpect(status().isOk())
                .andExpect(content().string(allOf(containsString("value=\"alice\""), containsString("이름은 필수입니다."), containsString("현재 비밀번호가 일치하지 않습니다."))));
        mvc.perform(post("/user/mypage/update").session(login("brand1")).param("name", "x")).andExpect(status().isForbidden());
    }

    // ---- C2, H8, H9

    @Test void socialAccountCannotUsePasswordLogin() throws Exception {
        loginFails("kakao_777", "pw");
    }

    @Test void newSocialAccountIsStoredByProviderAndReused() throws Exception {
        long id = kakao(888).getUser().getId();
        assertThat(kakao(888).getUser().getId()).isEqualTo(id);
        assertThat(one("SELECT CONCAT(provider,'/',provider_id,'/',auth_id) FROM User WHERE id=" + id, String.class)).isEqualTo("kakao/888/1");
        assertThat(kakao(777).getUser().getId()).isEqualTo(4L);
        assertThat(kakao(888).getAuthorities()).extracting(Object::toString).hasSize(1);
        loginFails("kakao_888", "pw");
    }

    @Test void socialMemberEditsProfileWithoutPassword() throws Exception {
        var auth = new org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken(
                kakao(777), kakao(777).getAuthorities(), "kakao");
        var social = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication(auth);
        mvc.perform(get("/user/mypage/update").with(social)).andExpect(status().isOk())
                .andExpect(content().string(not(containsString("name=\"password\""))));
        mvc.perform(post("/user/mypage/update").with(social).param("name", "변경").param("password", "x").param("rePassword", "x"))
                .andExpect(redirectedUrl("/user/mypage/detail"));
        assertThat(one("SELECT CONCAT(name, password) FROM User WHERE id=4", String.class)).isEqualTo("변경" + HASH);
    }

    @Test void deletedAndUnlinkedSocialAccountsAreRejected() {
        db.update("UPDATE User SET status_account='DELETED' WHERE id=4");
        assertThatThrownBy(() -> kakao(777)).hasStackTraceContaining(OAuth2AuthenticationException.class.getName());
        db.update("INSERT INTO User(auth_id, username, password, name) VALUES (1,'kakao_999',?,'선점')", HASH);
        assertThatThrownBy(() -> kakao(999)).hasStackTraceContaining(OAuth2AuthenticationException.class.getName());
    }

    // ---- C3, H9, H10

    private org.springframework.test.web.servlet.ResultActions signup(String username) throws Exception {
        return mvc.perform(post("/register/user").param("username", username).param("name", "n")
                .param("password", "password1").param("rePassword", "password1").param("provider", "kakao").param("providerId", "555"));
    }
    private org.springframework.test.web.servlet.ResultActions brandSignup(String username, String name) throws Exception {
        return mvc.perform(multipart("/register/brand").file(new MockMultipartFile("logo", new byte[0])).param("username", username)
                .param("name", name).param("phoneNum", "02").param("password", "password1").param("rePassword", "password1"));
    }

    @Test void userSignupRejectsReservedAndTakenNamesAndDropsSocialFields() throws Exception {
        for (String username : new String[]{"kakao_555", "KAKAO_555", " naver_x", "alice", "brand1"}) {
            signup(username).andExpect(status().isOk()).andExpect(view().name("register/user"));
        }
        assertThat(one("SELECT COUNT(*) FROM User", Integer.class)).isEqualTo(4);
        signup("carol").andExpect(redirectedUrl("/register/registerOk"));
        assertThat(one("SELECT COUNT(*) FROM User WHERE username='carol' AND provider IS NULL AND provider_id IS NULL", Integer.class)).isEqualTo(1);
        login("carol", "password1");
    }

    @Test void brandSignupLeavesUsersAloneAndSharesUsernameRule() throws Exception {
        for (String username : new String[]{"alice", "brand1", "kakao_1"}) {
            brandSignup(username, "N" + username).andExpect(redirectedUrl("/register/brand"));
        }
        brandSignup("fresh", "B1").andExpect(redirectedUrl("/register/brand")); // 브랜드명 중복
        assertThat(one("SELECT COUNT(*) FROM Brand", Integer.class)).isEqualTo(2);
        db.execute("ALTER TABLE Brand AUTO_INCREMENT = 3");
        brandSignup("brand3", "B3").andExpect(redirectedUrl("/register/registerOk"));
        assertThat(one("SELECT id FROM Brand WHERE username='brand3'", Long.class)).isEqualTo(3L);
        assertThat(one("SELECT auth_id FROM User WHERE id=3", Integer.class)).isEqualTo(1);
        db.update("UPDATE Brand SET approval='APPROVED' WHERE username='brand3'"); // 가입 승인
        mvc.perform(get("/brand/mypage/detail").session(login("brand3", "password1"))).andExpect(status().isOk());
    }

    @Test void databaseRejectsDuplicateNames() {
        assertThatThrownBy(() -> db.update("INSERT INTO User(auth_id, username, password, name) VALUES (1,'alice','x','x')"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> db.update("INSERT INTO User(auth_id, username, password, name, provider, provider_id) VALUES (1,'z','x','x','kakao','777')"))
                .isInstanceOf(DuplicateKeyException.class);
        assertThatThrownBy(() -> db.update("INSERT INTO Brand(auth_id, name, username, password, phone_num) VALUES (2,'z','brand1','x','1')"))
                .isInstanceOf(DuplicateKeyException.class);
    }

    // ---- C8

    @Test void commentsAreReadableByAnyoneButChangedOnlyByAuthor() throws Exception {
        mvc.perform(get("/comment/list/1")).andExpect(status().isOk()).andExpect(jsonPath("$.count").value(1));
        mvc.perform(post("/comment/write").param("post_id", "1").param("user_id", "2").param("content", "x"))
                .andExpect(redirectedUrl("/login"));
        mvc.perform(post("/comment/delete").param("id", "1")).andExpect(redirectedUrl("/login"));

        MockHttpSession bob = login("bob");
        mvc.perform(post("/comment/delete").session(bob).param("id", "1")).andExpect(status().isForbidden());
        mvc.perform(post("/comment/delete").session(bob).param("id", "999")).andExpect(status().isNotFound());
        mvc.perform(post("/comment/write").session(bob).param("post_id", "1").param("user_id", "2").param("content", "밥 댓글"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OK"));
        assertThat(one("SELECT user_id FROM Comment WHERE content='밥 댓글'", Long.class)).isEqualTo(3L);
        mvc.perform(post("/comment/write").session(login("brand1")).param("post_id", "1").param("content", "x")).andExpect(status().isForbidden());

        mvc.perform(post("/comment/delete").session(login("alice")).param("id", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("OK"));
        assertThat(one("SELECT COUNT(*) FROM Comment WHERE id=1", Integer.class)).isZero();
    }

    // ---- H1

    @Test void onlyOwningBrandChangesRental() throws Exception {
        MockHttpSession other = login("brand2");
        mvc.perform(post("/brand/rental/return/2").session(other)).andExpect(status().isForbidden());
        mvc.perform(post("/brand/delivery/complete").session(other).param("rentalId", "2")).andExpect(status().isForbidden());
        mvc.perform(post("/brand/rental/deactivate/3").session(other)).andExpect(status().isForbidden());
        assertThat(one("SELECT CONCAT(status, delivered) FROM Rental WHERE id=2", String.class)).isEqualTo("OVERDUE0");

        MockHttpSession owner = login("brand1");
        // - 연체 중이 아닌 회원과 관리자는 정지할 수 없음
        mvc.perform(post("/brand/rental/deactivate/2").session(owner)).andExpect(status().isForbidden());
        mvc.perform(post("/brand/rental/deactivate/1").session(owner)).andExpect(status().isForbidden());
        // - 이미 반납된 대여를 다시 반납해도 대여 중인 상품은 풀리지 않음
        mvc.perform(post("/brand/rental/return/1").session(owner)).andExpect(redirectedUrl("/brand/rental/list"));
        assertThat(one("SELECT is_available FROM Item WHERE id=1", Boolean.class)).isFalse();

        mvc.perform(post("/brand/rental/deactivate/3").session(owner)).andExpect(redirectedUrl("/brand/rental/list"));
        mvc.perform(post("/brand/delivery/complete").session(owner).param("rentalId", "2")).andExpect(content().string("OK"));
        mvc.perform(post("/brand/rental/return/2").session(owner)).andExpect(redirectedUrl("/brand/rental/list"));
        assertThat(one("SELECT CONCAT(status, delivered) FROM Rental WHERE id=2", String.class)).isEqualTo("RETURNED1");
        assertThat(one("SELECT is_available FROM Item WHERE id=1", Boolean.class)).isTrue();
        assertThat(one("SELECT GROUP_CONCAT(status_account ORDER BY id) FROM User WHERE id IN (1,2,3)", String.class)).isEqualTo("ACTIVE,ACTIVE,INACTIVE");
    }

    @Test void suspensionAndReleaseNeverReviveDeletedAccount() throws Exception {
        db.update("UPDATE User SET status_account='DELETED' WHERE id=3");
        mvc.perform(post("/brand/rental/deactivate/3").session(login("brand1"))).andExpect(status().is3xxRedirection());
        mvc.perform(post("/admin/users/3/release").session(login("admin"))).andExpect(status().isOk());
        assertThat(one("SELECT status_account FROM User WHERE id=3", String.class)).isEqualTo("DELETED");
    }

    // ---- H2

    @Test void onlyOwningBrandChangesLogo() throws Exception {
        MockHttpSession other = login("brand2");
        mvc.perform(post("/brand/attachment/delete").session(other).param("id", "1")).andExpect(status().isForbidden());
        mvc.perform(multipart("/brand/attachment/upload").file("file", new byte[0]).param("brandId", "1").session(login("alice")))
                .andExpect(status().isForbidden());
        assertThat(one("SELECT COUNT(*) FROM BrandAttachment", Integer.class)).isEqualTo(1);
        mvc.perform(post("/brand/attachment/delete").session(login("brand1")).param("id", "1")).andExpect(redirectedUrl("/brand/mypage/update"));
        assertThat(one("SELECT COUNT(*) FROM BrandAttachment", Integer.class)).isZero();
    }
}
