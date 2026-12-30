package com.lec.spring.phase4;

import com.lec.spring.domain.User;
import com.lec.spring.service.*;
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
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * - 대여·구독·포인트·환급 규칙을 실제 MySQL에서 동시 요청까지 확인
 * - 테스트마다 모든 테이블을 지우고 다시 만들므로 이름이 wearup_verify인 DB만 허용
 */
@EnabledIfEnvironmentVariable(named = "WEARUP_VERIFY_DB_URL", matches = "jdbc:mysql://(localhost|127\\.0\\.0\\.1)(:\\d+)?/wearup_verify([?].*)?")
@SpringBootTest
@AutoConfigureMockMvc
class BusinessRulesDatabaseTest {
    private static final String HASH = new BCryptPasswordEncoder(4).encode("pw");
    private static Path upload;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) throws Exception {
        upload = Files.createTempDirectory("wearup-phase4");
        registry.add("spring.datasource.url", () -> System.getenv("WEARUP_VERIFY_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("WEARUP_VERIFY_DB_USER", "root"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("WEARUP_VERIFY_DB_PASSWORD", ""));
        registry.add("app.upload.path.post", () -> upload.toString());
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
    @Autowired RentalService rentalService;
    @Autowired UserService userService;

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
    private static User address() { return User.builder().zipcode("1").address("서울").addressDetail("1호").phoneNum("010-1").build(); }

    // - 모든 작업을 같은 순간에 시작하고 성공한 수를 반환
    private static int together(List<Callable<Boolean>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (var task : tasks) results.add(pool.submit(() -> { start.await(); return task.call(); }));
            start.countDown();
            int succeeded = 0;
            for (var result : results) if (result.get(60, TimeUnit.SECONDS)) succeeded++;
            return succeeded;
        } finally { pool.shutdownNow(); }
    }
    private Callable<Boolean> rent(long userId, long itemId) {
        return () -> {
            try { rentalService.rentItem(userId, itemId, address()); return true; }
            catch (RentalRejectedException e) { return false; }
        };
    }

    // ---- B1 대여

    @Test void oneItemIsRentedByOnlyOneMember() throws Exception {
        assertThat(together(List.of(rent(2, 1), rent(3, 1), rent(4, 1), rent(5, 1), rent(6, 1)))).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM Rental WHERE item_id=1")).isEqualTo(1);
        // - 실패한 회원은 횟수도 줄지 않고 주소도 바뀌지 않음
        assertThat(num("SELECT SUM(rental_cnt) FROM User")).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM User WHERE address IS NOT NULL")).isEqualTo(1);
    }

    @Test void memberCannotExceedLimitWithParallelRequests() throws Exception {
        assertThat(together(List.of(rent(2, 1), rent(2, 2), rent(2, 3), rent(2, 4), rent(2, 5), rent(2, 6)))).isEqualTo(3);
        assertThat(num("SELECT rental_cnt FROM User WHERE id=2")).isEqualTo(3);
        // - 한도를 넘겨 실패한 상품은 다시 대여 가능 상태로 남음
        assertThat(num("SELECT COUNT(*) FROM Item WHERE is_available")).isEqualTo(3);
    }

    @Test void deletedItemExpiredPlanAndSuspendedMemberAreRejected() {
        db.update("UPDATE Item SET is_exist=false WHERE id=1");
        db.update("UPDATE User SET paid_at = NOW() - INTERVAL 28 DAY WHERE id=3");
        db.update("UPDATE User SET status_account='INACTIVE' WHERE id=4");
        assertThatThrownBy(() -> rentalService.rentItem(2L, 1L, address())).isInstanceOf(RentalRejectedException.class);
        assertThatThrownBy(() -> rentalService.rentItem(3L, 2L, address())).isInstanceOf(RentalRejectedException.class);
        assertThatThrownBy(() -> rentalService.rentItem(4L, 2L, address())).isInstanceOf(RentalRejectedException.class);
        assertThat(num("SELECT COUNT(*) FROM Rental")).isZero();
    }

    @Test void orderPageExplainsWhyRentalFailed() throws Exception {
        rentalService.rentItem(3L, 1L, address());
        MockHttpSession user = login("user2");
        var order = post("/order/complete/{id}", 1).with(csrf()).session(user).param("phoneNum", "010-1").param("address", "서울").param("addressDetail", "1호");
        var failed = mvc.perform(order).andExpect(redirectedUrl("/order/detail/1")).andReturn();
        mvc.perform(get("/order/detail/1").session(user).flashAttrs(failed.getFlashMap()))
                .andExpect(content().string(containsString("이미 대여 중이거나")));
        mvc.perform(post("/order/complete/{id}", 2).with(csrf()).session(user).param("phoneNum", "010-1").param("address", "서울").param("addressDetail", "1호"))
                .andExpect(redirectedUrl("/order/complete/2"));
        mvc.perform(get("/item/detail/999")).andExpect(status().isNotFound());
    }

    @Test void brandCannotReopenRentedItem() throws Exception {
        rentalService.rentItem(2L, 1L, address());
        MockHttpSession brand = login("brand1");
        for (int id : new int[]{1, 2}) {
            mvc.perform(multipart("/brand/item/update").with(csrf()).session(brand).param("id", "" + id).param("name", "새이름")
                    .param("description", "설명").param("category", "상의").param("statusItem", "A").param("isAvailable", "true")).andExpect(status().isOk());
        }
        assertThat(num("SELECT is_available FROM Item WHERE id=1")).isZero();
        assertThat(num("SELECT is_available FROM Item WHERE id=2")).isEqualTo(1);
        mvc.perform(post("/brand/rental/return/" + num("SELECT id FROM Rental")).with(csrf()).session(brand));
        assertThat(num("SELECT is_available FROM Item WHERE id=1")).isEqualTo(1);
    }

    // ---- B2 구독

    @Test void doubleClickPaysOnlyOnce() throws Exception {
        db.update("UPDATE User SET plan_id=NULL, status_plan='INACTIVE', paid_at=NULL");
        Callable<Boolean> pay = () -> userService.subscribe(2L, 1L);
        assertThat(together(List.of(pay, pay, pay, pay))).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM Payment")).isEqualTo(1);
        MockHttpSession user = login("user3");
        mvc.perform(post("/user/payment").with(csrf()).session(user)).andExpect(redirectedUrl("/user/payment"));
        mvc.perform(post("/user/payment").with(csrf()).session(user).param("planId", "99")).andExpect(redirectedUrl("/user/payment"));
        mvc.perform(post("/user/payment").with(csrf()).session(user).param("planId", "2")).andExpect(redirectedUrl("/user/mypage/detail"));
        assertThat(num("SELECT price FROM Payment WHERE user_id=3")).isEqualTo(70000);
    }

    @Test void planEndsOnDay28AndCanBeRenewedTheSameDay() throws Exception {
        db.update("UPDATE User SET paid_at = NOW() - INTERVAL 27 DAY WHERE id=2");
        db.update("UPDATE User SET paid_at = NOW() - INTERVAL 28 DAY WHERE id=3");
        db.update("UPDATE User SET paid_at = NOW() - INTERVAL 40 DAY WHERE id=4");
        // - 스케줄러가 실행되기 전에도 만료로 판정
        assertThat(userService.hasActivePlan(2L)).isTrue();
        assertThat(userService.hasActivePlan(3L)).isFalse();
        assertThat(userService.subscribe(2L, 1L)).isFalse();
        // - 28일째에 실행되지 못했어도 다음 실행에서 해지
        userService.updatePlan();
        assertThat(db.queryForList("SELECT id FROM User WHERE plan_id IS NULL AND id > 1 ORDER BY id", Integer.class)).containsExactly(3, 4);
        assertThat(userService.subscribe(3L, 2L)).isTrue();
    }

    @Test void weeklyCountIsCorrectEvenIfSchedulerSkippedDays() {
        // - 9일 전 결제: 이번 주는 이틀 전에 시작
        db.update("UPDATE User SET paid_at = NOW() - INTERVAL 9 DAY, rental_cnt=3 WHERE id=2");
        for (int days : new int[]{8, 5, 1}) db.update("INSERT INTO Rental(user_id, item_id, rented_at, return_due_at) VALUES (2,1,NOW() - INTERVAL ? DAY,NOW())", days);
        userService.updateRentalCnt();
        userService.updateRentalCnt();
        assertThat(num("SELECT rental_cnt FROM User WHERE id=2")).isEqualTo(1);
    }

    // ---- H7 포인트

    private Callable<Boolean> write(MockHttpSession session) throws Exception {
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "png", out);
        return () -> mvc.perform(multipart("/post/write").file(new MockMultipartFile("upfile0", "a.png", "image/png", out.toByteArray()))
                .with(csrf()).session(session).param("content", "본문").param("items", "셔츠")).andReturn().getModelAndView().getViewName().equals("post/writeOk");
    }

    @Test void pointIsPaidOncePerDayAndTakenBackOnDelete() throws Exception {
        MockHttpSession user = login("user2");
        assertThat(together(List.of(write(user), write(user), write(user), write(user)))).isEqualTo(4);
        assertThat(num("SELECT point FROM User WHERE id=2")).isEqualTo(500);
        for (int id : db.queryForList("SELECT id FROM Post", Integer.class)) {
            mvc.perform(post("/post/delete").with(csrf()).session(user).param("id", "" + id)).andExpect(status().isOk());
        }
        assertThat(num("SELECT point FROM User WHERE id=2")).isZero();
        write(user).call();
        db.update("UPDATE Post SET created_at = NOW() - INTERVAL 1 DAY");
        write(user).call();
        assertThat(num("SELECT point FROM User WHERE id=2")).isEqualTo(1000);
        // - 이미 환급해서 모자라면 0까지만 회수
        db.update("UPDATE User SET point = 100 WHERE id=2");
        mvc.perform(post("/post/delete").with(csrf()).session(user).param("id", "" + num("SELECT MAX(id) FROM Post")));
        assertThat(num("SELECT point FROM User WHERE id=2")).isZero();
    }

    // ---- B3 환급

    private Callable<Boolean> refund(MockHttpSession session, String amount) {
        return () -> mvc.perform(post("/user/mypage/point").with(csrf()).session(session).param("amount", amount).param("bankName", "은행")
                .param("holder", "예금주").param("accountNumber", "123-456-7890")).andReturn().getFlashMap().containsKey("success");
    }

    @Test void refundIsStoredWithAccountAndCannotOverdraw() throws Exception {
        db.update("UPDATE User SET point = 25000 WHERE id=2");
        MockHttpSession user = login("user2");
        assertThat(together(List.of(refund(user, "10000"), refund(user, "10000"), refund(user, "10000")))).isEqualTo(2);
        assertThat(num("SELECT point FROM User WHERE id=2")).isEqualTo(5000);
        assertThat(num("SELECT COUNT(*) FROM RefundRequest WHERE account_number='123-456-7890' AND status='REQUESTED'")).isEqualTo(2);
        mvc.perform(get("/user/mypage/point").session(user)).andExpect(content().string(containsString("10,000원 · 신청됨")));
    }

    @Test void adminCompletesOrRejectsOnlyOnce() throws Exception {
        db.update("UPDATE User SET point = 20000 WHERE id=2");
        MockHttpSession user = login("user2"), admin = login("admin");
        refund(user, "10000").call();
        refund(user, "10000").call();
        mvc.perform(get("/admin/refunds").session(admin)).andExpect(content().string(containsString("123-456-7890")));
        mvc.perform(get("/admin/refunds").session(user)).andExpect(status().isForbidden());
        mvc.perform(post("/admin/refunds/1/complete").with(csrf()).session(user)).andExpect(status().isForbidden());

        mvc.perform(post("/admin/refunds/1/complete").with(csrf()).session(admin)).andExpect(redirectedUrl("/admin/refunds"));
        mvc.perform(post("/admin/refunds/1/reject").with(csrf()).session(admin)).andExpect(status().isConflict());
        assertThat(num("SELECT point FROM User WHERE id=2")).isZero();
        Callable<Boolean> reject = () -> mvc.perform(post("/admin/refunds/2/reject").with(csrf()).session(admin)).andReturn().getResponse().getStatus() == 302;
        assertThat(together(List.of(reject, reject, reject))).isEqualTo(1);
        assertThat(num("SELECT point FROM User WHERE id=2")).isEqualTo(10000);
        assertThat(db.queryForList("SELECT DISTINCT account_number FROM RefundRequest", String.class)).containsExactly("********7890");
    }

    // ---- B4, B6 화면

    @Test void postDetailOpensForEveryKindOfVisitor() throws Exception {
        db.update("INSERT INTO Post(id, user_id, content, items) VALUES (1,2,'본문','i')");
        for (String name : List.of("brand1", "admin", "user3")) {
            mvc.perform(get("/post/detail/1").session(login(name))).andExpect(status().isOk()).andExpect(content().string(not(containsString("id=\"btnDel\""))));
        }
        mvc.perform(get("/post/detail/1").session(login("user2"))).andExpect(content().string(allOf(containsString("id=\"btnDel\""), containsString("logged_id = 2"))));
        mvc.perform(get("/post/detail/1")).andExpect(status().isOk());
        mvc.perform(get("/post/detail/999")).andExpect(status().isNotFound());
    }

    @Test void listsArePagedAndKeepImagesAndCounts() throws Exception {
        for (int i = 1; i <= 16; i++) db.update("INSERT INTO Post(id, user_id, content, items) VALUES (?,2,?,'i')", i, "<p>본문" + i + "</p>");
        db.update("INSERT INTO Attachment(post_id, filename) VALUES (16,'first.png'),(16,'second.png')");
        db.update("INSERT INTO Comment(user_id, post_id, content) VALUES (2,16,'c'),(3,16,'c')");
        mvc.perform(get("/post/list")).andExpect(content().string(allOf(containsString(">본문16<"), containsString(">본문2<"), not(containsString(">본문1<")),
                containsString("/upload/post/first.png"), not(containsString("second.png")), containsString("<span>2</span>"), containsString("/post/list?page=2"))));
        mvc.perform(get("/post/list").param("page", "2")).andExpect(content().string(allOf(containsString(">본문1<"), not(containsString("data-next-page")))));
        for (String page : List.of("0", "-5", "2147483647")) mvc.perform(get("/post/list").param("page", page)).andExpect(status().isOk());

        for (int i = 7; i <= 10; i++) db.update("INSERT INTO Item(id, brand_id, name, category, item_status) VALUES (?,1,?,'하의','A')", i, "바지" + i);
        db.update("INSERT INTO ItemAttachment(item_id, sourcename, filename) VALUES (10,'s','item.png')");
        mvc.perform(get("/item/list")).andExpect(content().string(allOf(containsString("item.png"), containsString("바지10"), not(containsString("셔츠1<")), containsString("/item/list?page=2"))));
        mvc.perform(get("/item/list").param("page", "2")).andExpect(content().string(containsString("셔츠1<")));
        mvc.perform(get("/item/category/{c}", "하의")).andExpect(content().string(allOf(containsString("바지7"), not(containsString("셔츠")), not(containsString("data-next-page")))));
        mvc.perform(get("/brand/list").session(login("brand1"))).andExpect(content().string(allOf(containsString("item.png"), containsString("셔츠1<"))));
        db.update("INSERT INTO Attachment(post_id, filename) VALUES (1,'mine.png')");
        mvc.perform(get("/user/mypage/detail").session(login("user2"))).andExpect(status().isOk()).andExpect(content().string(allOf(containsString("mine.png"), containsString("first.png"))));
    }
}
