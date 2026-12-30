package com.lec.spring.phase3;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.regex.*;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * - CSRF 토큰을 자동으로 넣지 않으므로 토큰이 없는 요청이 실제로 막히는지 확인
 * - 테스트마다 모든 테이블을 지우고 다시 만들므로 이름이 wearup_verify인 DB만 허용
 */
@EnabledIfEnvironmentVariable(named = "WEARUP_VERIFY_DB_URL", matches = "jdbc:mysql://(localhost|127\\.0\\.0\\.1)(:\\d+)?/wearup_verify([?].*)?")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class PlatformDatabaseTest {
    private static final String HASH = new BCryptPasswordEncoder(4).encode("pw");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("WEARUP_VERIFY_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("WEARUP_VERIFY_DB_USER", "root"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("WEARUP_VERIFY_DB_PASSWORD", ""));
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
    @Autowired RequestMappingHandlerMapping requestMappingHandlerMapping;
    @LocalServerPort int port;

    @BeforeEach void seed() {
        new ResourceDatabasePopulator(new FileSystemResource("ERD/wearup_ddl.sql")).execute(db.getDataSource());
        db.update("INSERT INTO Authority(id, grade) VALUES (1,'USER'),(2,'BRAND'),(3,'ADMIN')");
        db.update("INSERT INTO User(id, auth_id, username, password, name) VALUES (1,3,'admin',?,'관리자'),(2,1,'alice',?,'앨리스')", HASH, HASH);
        db.update("INSERT INTO Brand(id, auth_id, name, username, password, phone_num, approval) VALUES (1,2,'B1','brand1',?,'02','APPROVED')", HASH);
        db.update("INSERT INTO Item(id, brand_id, name, category, item_status) VALUES (1,1,'셔츠','상의','A')");
        db.update("INSERT INTO Rental(id, user_id, item_id, return_due_at, status, returned_at) VALUES (1,2,1,NOW(),'RETURNED',NOW())");
        db.update("INSERT INTO Post(id, user_id, content, items) VALUES (1,2,'본문','i')");
    }

    private static RequestPostProcessor ip(String address) {
        return request -> { request.setRemoteAddr(address); return request; };
    }
    private MockHttpSession login(String username, String password) throws Exception {
        var result = mvc.perform(post("/login").with(csrf()).param("username", username).param("password", password)).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).as("login " + username).doesNotContain("error");
        return (MockHttpSession) result.getRequest().getSession();
    }
    private <T> T one(String sql, Class<T> type) { return db.queryForObject(sql, type); }

    // ---- 첫 화면

    @Test void firstPageIsLoginUntilSignedIn() throws Exception {
        mvc.perform(get("/")).andExpect(redirectedUrl("/login"));
        mvc.perform(get("/post/list")).andExpect(status().isOk());
        for (String username : List.of("alice", "brand1", "admin")) {
            mvc.perform(get("/").session(login(username, "pw"))).andExpect(redirectedUrl("/post/list"));
        }
    }

    // ---- H4

    @Test void everyChangingEndpointRejectsRequestsWithoutToken() throws Exception {
        MockHttpSession[] sessions = {login("alice", "pw"), login("brand1", "pw"), login("admin", "pw")};
        List<String> paths = new ArrayList<>(List.of("/login", "/logout"));
        requestMappingHandlerMapping.getHandlerMethods().forEach((info, method) -> {
            if (info.getMethodsCondition().getMethods().contains(RequestMethod.POST)) paths.addAll(info.getPatternValues());
        });
        assertThat(paths).hasSizeGreaterThan(20);
        for (String path : paths) for (MockHttpSession session : sessions) {
            mvc.perform(post(path.replaceAll("\\{\\w+}", "1")).session(session)).andExpect(status().isForbidden());
        }
        assertThat(one("SELECT COUNT(*) FROM User WHERE status_account='DELETED'", Integer.class)).isZero();
    }

    @Test void expiredFormExplainsWhatHappened() throws Exception {
        mvc.perform(post("/login").param("username", "alice").param("password", "pw")).andExpect(status().isForbidden())
                .andExpect(content().string(containsString("화면이 만료되었습니다")));
    }

    @Test void pagesCarryTokenAndLogoutIsForm() throws Exception {
        mvc.perform(get("/login")).andExpect(content().string(containsString("name=\"_csrf\"")));
        MockHttpSession alice = login("alice", "pw");
        mvc.perform(get("/post/detail/1").session(alice)).andExpect(content().string(allOf(
                containsString("data-header=\"X-CSRF-TOKEN\""), containsString("action=\"/logout\""))));
        mvc.perform(post("/logout").with(csrf()).session(alice)).andExpect(redirectedUrl("/login?logout"));
        assertThat(alice.isInvalid()).isTrue();
    }

    @Test void withdrawalEndsSession() throws Exception {
        MockHttpSession alice = login("alice", "pw"), brand = login("brand1", "pw");
        mvc.perform(post("/user/withdraw").with(csrf()).session(alice)).andExpect(redirectedUrl("/login?logout"));
        mvc.perform(post("/brand/mypage/delete").with(csrf()).session(brand)).andExpect(status().isOk());
        assertThat(alice.isInvalid()).isTrue();
        assertThat(brand.isInvalid()).isTrue();
    }

    // ---- CSP

    @Test void everyInlineScriptHasFreshNonce() throws Exception {
        MockHttpSession alice = login("alice", "pw"), brand = login("brand1", "pw"), admin = login("admin", "pw");
        Map<String, MockHttpSession> pages = new LinkedHashMap<>();
        for (String p : List.of("/login", "/register/user", "/register/brand", "/register/kind", "/register/registerOk", "/post/list", "/item/list", "/item/detail/1")) pages.put(p, new MockHttpSession());
        for (String p : List.of("/post/detail/1", "/post/write", "/post/update/1", "/user/mypage/detail", "/user/mypage/update", "/user/mypage/point", "/user/payment")) pages.put(p, alice);
        for (String p : List.of("/brand/list", "/brand/item/write", "/brand/item/detail/1", "/brand/item/update/1", "/brand/mypage/detail", "/brand/mypage/update", "/brand/rental/list", "/brand/delivery/list")) pages.put(p, brand);
        for (String p : List.of("/admin/users", "/admin/sales", "/admin/refunds", "/admin/brands")) pages.put(p, admin);
        Set<String> nonces = new HashSet<>();
        for (var page : pages.entrySet()) {
            var response = mvc.perform(get(page.getKey()).session(page.getValue())).andExpect(status().isOk()).andReturn().getResponse();
            Matcher nonce = Pattern.compile("'nonce-([^']+)'").matcher(response.getHeader("Content-Security-Policy"));
            assertThat(nonce.find()).isTrue();
            // - 주소 검색 팝업이 막히지 않게 허용한 주소
            assertThat(response.getHeader("Content-Security-Policy")).contains("frame-src postcode.map.kakao.com");
            assertThat(nonces.add(nonce.group(1))).isTrue();
            String html = response.getContentAsString();
            assertThat(html).as(page.getKey()).doesNotContainPattern("\\son(click|submit|change|load|error)=");
            Matcher script = Pattern.compile("<script([^>]*)>").matcher(html);
            while (script.find()) {
                String attributes = script.group(1);
                if (attributes.contains("src=\"/js/")) continue;
                assertThat(attributes.replace("&#43;", "+").replace("&#61;", "=")).as(page.getKey()).contains("nonce=\"" + nonce.group(1) + "\"");
                if (attributes.contains("src=") && !attributes.contains("daumcdn")) assertThat(attributes).contains("integrity=\"sha384-");
            }
        }
    }

    // ---- 로그인 시도 제한

    @Test void repeatedFailuresAreBlockedEvenWithCorrectPassword() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/login").with(csrf()).with(ip("9.9.9.1")).param("username", "alice").param("password", "wrong"))
                    .andExpect(redirectedUrlPattern("/login?error=true*"));
        }
        var blocked = mvc.perform(post("/login").with(csrf()).with(ip("9.9.9.1")).param("username", "alice").param("password", "pw")).andReturn();
        assertThat(java.net.URLDecoder.decode(blocked.getResponse().getRedirectedUrl(), "UTF-8")).contains("로그인 시도가 너무 많습니다");
        login("alice", "pw");
    }

    // ---- 비밀번호 정책

    @Test void passwordChangeNeedsCurrentPasswordAndIsOptional() throws Exception {
        MockHttpSession alice = login("alice", "pw");
        mvc.perform(post("/user/mypage/update").with(csrf()).session(alice).param("name", "새이름"))
                .andExpect(redirectedUrl("/user/mypage/detail"));
        assertThat(one("SELECT CONCAT(name, password) FROM User WHERE id=2", String.class)).isEqualTo("새이름" + HASH);
        mvc.perform(post("/user/mypage/update").with(csrf()).session(alice).param("name", "n").param("currentPassword", "wrong")
                .param("password", "newpassword").param("rePassword", "newpassword"))
                .andExpect(content().string(containsString("현재 비밀번호가 일치하지 않습니다.")));
        mvc.perform(post("/user/mypage/update").with(csrf()).session(alice).param("name", "n").param("currentPassword", "pw")
                .param("password", "short").param("rePassword", "short"))
                .andExpect(content().string(containsString("8자 이상")));
        assertThat(one("SELECT password FROM User WHERE id=2", String.class)).isEqualTo(HASH);
        mvc.perform(post("/user/mypage/update").with(csrf()).session(alice).param("name", "n").param("currentPassword", "pw")
                .param("password", "newpassword").param("rePassword", "newpassword")).andExpect(redirectedUrl("/user/mypage/detail"));
        login("alice", "newpassword");

        MockHttpSession brand = login("brand1", "pw");
        mvc.perform(post("/brand/mypage/update").with(csrf()).session(brand).param("phoneNum", "02").param("password", "newpassword").param("password2", "newpassword"))
                .andExpect(flash().attribute("error_password", "현재 비밀번호가 일치하지 않습니다."));
        mvc.perform(post("/brand/mypage/update").with(csrf()).session(brand).param("phoneNum", "02").param("currentPassword", "pw")
                .param("password", "newpassword").param("password2", "newpassword")).andExpect(view().name("brand/mypage/updateOk"));
        login("brand1", "newpassword");
    }

    @Test void signupRejectsShortPasswordAndDoesNotKeepIt() throws Exception {
        mvc.perform(post("/register/user").with(csrf()).param("username", "carol").param("name", "n").param("password", "short").param("rePassword", "short"))
                .andExpect(content().string(allOf(containsString("8자 이상"), not(containsString("value=\"short\"")))));
        var flash = mvc.perform(multipart("/register/brand").file(new org.springframework.mock.web.MockMultipartFile("logo", new byte[0])).with(csrf()).param("username", "fresh").param("name", "F").param("phoneNum", "02")
                .param("password", "short").param("rePassword", "short")).andExpect(redirectedUrl("/register/brand")).andReturn().getFlashMap();
        assertThat(new HashMap<String, Object>(flash)).containsKey("error_password").doesNotContainKeys("password", "rePassword").doesNotContainValue("short");
        mvc.perform(multipart("/register/brand").file(new org.springframework.mock.web.MockMultipartFile("logo", new byte[0])).with(csrf()).param("username", "fresh")).andExpect(redirectedUrl("/register/brand"));
    }

    // ---- 쿠키와 프록시

    @Test void sessionCookieFollowsProxyScheme() throws Exception {
        for (String scheme : List.of("http", "https")) {
            var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/login"))
                    .header("X-Forwarded-Proto", scheme).header("X-Forwarded-For", "203.0.113.7").build(), HttpResponse.BodyHandlers.ofString());
            String cookie = response.headers().firstValue("Set-Cookie").orElseThrow();
            assertThat(cookie).contains("HttpOnly", "SameSite=Lax");
            assertThat(cookie.contains("Secure")).isEqualTo(scheme.equals("https"));
            assertThat(response.headers().firstValue("Strict-Transport-Security").isPresent()).isEqualTo(scheme.equals("https"));
        }
    }
}
