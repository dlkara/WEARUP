package com.lec.spring.phase2;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.LinkedMultiValueMap;

import java.nio.file.*;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * - 전체 애플리케이션과 실제 MySQL·임시 업로드 폴더로 확인
 * - 테스트마다 모든 테이블을 지우고 다시 만들므로 이름이 wearup_verify인 DB만 허용
 */
@EnabledIfEnvironmentVariable(named = "WEARUP_VERIFY_DB_URL", matches = "jdbc:mysql://(localhost|127\\.0\\.0\\.1)(:\\d+)?/wearup_verify([?].*)?")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate
class UploadDatabaseTest {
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
    @TempDir static Path uploads;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("WEARUP_VERIFY_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("WEARUP_VERIFY_DB_USER", "root"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("WEARUP_VERIFY_DB_PASSWORD", ""));
        for (String type : List.of("post", "item", "brand")) {
            registry.add("app.upload.path." + type, () -> uploads.resolve(type).toString().replace('\\', '/'));
        }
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
    @Autowired TestRestTemplate http;
    private byte[] png;

    @BeforeEach void seed() throws Exception {
        png = FileStorageServiceTest.image("png", 20, 20);
        try (var files = Files.walk(uploads)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) Files.delete(file);
        }
        new ResourceDatabasePopulator(new FileSystemResource("ERD/wearup_ddl.sql")).execute(db.getDataSource());
        db.update("INSERT INTO Authority(id, grade) VALUES (1,'USER'),(2,'BRAND'),(3,'ADMIN')");
        db.update("INSERT INTO User(id, auth_id, username, password, name) VALUES (2,1,'alice',?,'앨리스')", HASH);
        db.update("INSERT INTO Brand(id, auth_id, name, username, password, phone_num, approval) VALUES (1,2,'B1','brand1',?,'02','APPROVED')", HASH);
    }

    private MockHttpSession login(String username) throws Exception { return login(username, "pw"); }
    private MockHttpSession login(String username, String password) throws Exception {
        var result = mvc.perform(post("/login").param("username", username).param("password", password)).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).doesNotContain("error");
        return (MockHttpSession) result.getRequest().getSession();
    }
    private <T> T one(String sql, Class<T> type) { return db.queryForObject(sql, type); }
    private List<String> stored() throws Exception {
        try (var files = Files.walk(uploads)) {
            return files.filter(Files::isRegularFile).map(p -> uploads.relativize(p).toString().replace('\\', '/')).toList();
        }
    }
    private MockMultipartFile image(String field) { return new MockMultipartFile(field, "../../../사진.html", "text/html", png); }
    private MockMultipartFile fake(String field) {
        return new MockMultipartFile(field, "photo.png", "image/png", "<script>alert(1)</script>".getBytes());
    }

    @Test void postLifecycleStoresSafeFileAndCleanContent() throws Exception {
        MockHttpSession alice = login("alice");
        mvc.perform(multipart("/post/write").file(fake("upfile0")).session(alice).param("content", "본문").param("items", "셔츠"))
                .andExpect(redirectedUrl("/post/write"));
        assertThat(one("SELECT COUNT(*) FROM Post", Integer.class)).isZero();
        assertThat(stored()).isEmpty();

        mvc.perform(multipart("/post/write").file(image("upfile0")).session(alice)
                        .param("content", "<p>본문</p><img src=x onerror=alert(1)>").param("items", "셔츠"))
                .andExpect(view().name("post/writeOk"));
        assertThat(one("SELECT content FROM Post", String.class)).contains("<p>본문</p>").doesNotContain("onerror");
        assertThat(stored()).singleElement().asString().matches("post/[0-9a-f-]{36}\\.png");
        assertThat(one("SELECT sourcename FROM Attachment", String.class)).isEqualTo("사진.html");
        mvc.perform(get("/upload/" + stored().get(0))).andExpect(status().isOk()).andExpect(content().contentType("image/png"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", containsString("sandbox")));

        long id = one("SELECT id FROM Post", Long.class);
        mvc.perform(multipart("/post/update").file(fake("upfile0")).session(alice).param("id", "" + id).param("content", "수정").param("items", "셔츠"))
                .andExpect(view().name("post/update")).andExpect(content().string(containsString("이미지만 업로드할 수 있습니다")));
        mvc.perform(multipart("/post/update").file(image("upfile0")).session(alice).param("id", "" + id)
                        .param("content", "수정<script>alert(1)</script>").param("items", "셔츠")
                        .param("delFile", one("SELECT id FROM Attachment", String.class)))
                .andExpect(view().name("post/updateOk"));
        assertThat(one("SELECT content FROM Post", String.class)).isEqualTo("수정");
        assertThat(stored()).hasSize(1);
        mvc.perform(post("/post/delete").session(alice).param("id", "" + id)).andExpect(view().name("post/deleteOk"));
        assertThat(stored()).isEmpty();
    }

    @Test void oldPostsAndRedisplayedInputAreRenderedSafely() throws Exception {
        MockHttpSession alice = login("alice");
        db.update("INSERT INTO Post(id, user_id, content, items) VALUES (1,2,'<b>옛글</b><img src=x onerror=alert(1)>','i')");
        mvc.perform(get("/post/detail/1")).andExpect(status().isOk())
                .andExpect(content().string(allOf(containsString("<b>옛글</b>"), not(containsString("onerror")))));
        // - 다시 보여주는 입력값
        var failed = mvc.perform(multipart("/post/write").session(alice)
                .param("content", "<b>x</b><img src=x onerror=alert(1)>").param("items", "</textarea><script>alert(1)</script>")).andReturn();
        mvc.perform(get("/post/write").session(alice).flashAttrs(failed.getFlashMap())).andExpect(status().isOk())
                .andExpect(content().string(allOf(containsString("&lt;b&gt;x&lt;/b&gt;"), not(containsString("onerror")), not(containsString("<script>alert(1)")))));
        mvc.perform(multipart("/post/update").session(alice).param("id", "1").param("content", "<img src=x onerror=alert(1)>").param("items", "i"))
                .andExpect(view().name("post/update")).andExpect(content().string(not(containsString("onerror"))));
    }

    @Test void itemImagesAreCheckedBeforeSavingAndReplaced() throws Exception {
        MockHttpSession brand = login("brand1");
        mvc.perform(multipart("/brand/item/write").file(fake("itemImage")).session(brand).param("name", "n").param("description", "d")
                .param("category", "상의").param("statusItem", "A")).andExpect(view().name("brand/item/write"))
                .andExpect(content().string(containsString("이미지만 업로드할 수 있습니다")));
        assertThat(one("SELECT COUNT(*) FROM Item", Integer.class)).isZero();
        mvc.perform(multipart("/brand/item/write").file(image("itemImage")).session(brand).param("name", "n").param("description", "d")
                .param("category", "상의").param("statusItem", "A")).andExpect(view().name("brand/item/writeOk"));
        String before = stored().get(0);
        String id = one("SELECT id FROM Item", String.class);
        mvc.perform(multipart("/brand/item/update").file(fake("itemImage")).session(brand).param("id", id).param("name", "n2").param("description", "d")
                .param("category", "상의").param("statusItem", "A").param("isAvailable", "true")).andExpect(view().name("brand/item/update"))
                .andExpect(content().string(containsString("이미지만 업로드할 수 있습니다")));
        assertThat(stored()).containsExactly(before);
        mvc.perform(multipart("/brand/item/update").file(image("itemImage")).session(brand).param("id", id).param("name", "n2").param("description", "d")
                .param("category", "상의").param("statusItem", "A").param("isAvailable", "true")).andExpect(view().name("brand/item/updateOk"));
        assertThat(stored()).hasSize(1).doesNotContain(before);
    }

    @Test void brandLogosAreCheckedOnSignupUpdateAndDirectUpload() throws Exception {
        for (MockMultipartFile logo : List.of(fake("logo"), image("logo"))) {
            mvc.perform(multipart("/register/brand").file(logo).param("username", "fresh").param("name", "F")
                    .param("phoneNum", "02").param("password", "password1").param("rePassword", "password1"))
                    .andExpect(redirectedUrl(logo.getContentType().equals("text/html") ? "/register/registerOk" : "/register/brand"));
        }
        assertThat(one("SELECT COUNT(*) FROM Brand", Integer.class)).isEqualTo(2);
        assertThat(stored()).hasSize(1);
        String before = stored().get(0);

        db.update("UPDATE Brand SET approval='APPROVED' WHERE username='fresh'"); // 가입 승인
        MockHttpSession fresh = login("fresh", "password1");
        mvc.perform(multipart("/brand/mypage/update").file(fake("logo")).session(fresh).param("phoneNum", "02-1111-2222").param("description", "d"))
                .andExpect(redirectedUrl("/brand/mypage/update")).andExpect(flash().attributeExists("error_logo"));
        assertThat(stored()).containsExactly(before);
        mvc.perform(multipart("/brand/mypage/update").file(image("logo")).session(fresh).param("phoneNum", "02-1111-2222").param("description", "d"))
                .andExpect(view().name("brand/mypage/updateOk"));
        assertThat(stored()).hasSize(1).doesNotContain(before);

        mvc.perform(multipart("/brand/attachment/upload").file(fake("file")).session(fresh));
        assertThat(stored()).hasSize(1);
        mvc.perform(multipart("/brand/attachment/upload").file(image("file")).session(fresh));
        assertThat(stored()).hasSize(2);
        mvc.perform(post("/brand/attachment/delete").session(fresh).param("id", one("SELECT MAX(id) FROM BrandAttachment", String.class)))
                .andExpect(redirectedUrl("/brand/mypage/update"));
        assertThat(stored()).hasSize(1);
    }

    @Test void leftoverHtmlInUploadFolderIsSandboxed() throws Exception {
        Files.createDirectories(uploads.resolve("post"));
        Files.writeString(uploads.resolve("post/old.html"), "<script>alert(1)</script>");
        mvc.perform(get("/upload/post/old.html")).andExpect(header().string("Content-Security-Policy", "default-src 'none'; sandbox"));
        mvc.perform(get("/login")).andExpect(header().string("Content-Security-Policy", not(containsString("sandbox"))));
    }

    @ParameterizedSizes void oversizedRequestGetsMessage(int megabytes) {
        var body = new LinkedMultiValueMap<String, Object>();
        body.add("logo", new ByteArrayResource(new byte[megabytes * 1024 * 1024]) {
            @Override public String getFilename() { return "big.png"; }
        });
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(org.springframework.http.MediaType.MULTIPART_FORM_DATA);
        ResponseEntity<String> response = http.postForEntity("/register/brand", new HttpEntity<>(body, headers), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
        assertThat(response.getBody()).contains("5MB");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {6, 25})
    @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)
    @interface ParameterizedSizes { }
}
