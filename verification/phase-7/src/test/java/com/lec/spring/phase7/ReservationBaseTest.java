package com.lec.spring.phase7;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.lec.spring.domain.User;
import com.lec.spring.scheduler.RentalScheduler;
import com.lec.spring.security.MutationLog;
import com.lec.spring.service.*;
import com.lec.spring.util.KoreaTime;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.env.Environment;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * - 예약 기반 대여 규칙(대여 기간, 정비, 주간 횟수, 브랜드 중지, 마이그레이션)을 실제 MySQL에서 확인
 * - 테스트마다 모든 테이블을 지우고 다시 만들므로 이름이 wearup_verify인 DB만 허용
 */
@EnabledIfEnvironmentVariable(named = "WEARUP_VERIFY_DB_URL", matches = "jdbc:mysql://(localhost|127\\.0\\.0\\.1)(:\\d+)?/wearup_verify([?].*)?")
@SpringBootTest
@AutoConfigureMockMvc
class ReservationBaseTest {
    private static final String HASH = new BCryptPasswordEncoder(4).encode("pw");
    private static final String LIMIT_MESSAGE = "대여할 수 없습니다.";
    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("M월 d일");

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
    @Autowired DataSource dataSource;
    @Autowired Environment env;
    @Autowired RentalService rentalService;
    @Autowired ReservationService reservationService;
    // - 매분 도는 시작 작업이 테스트 사이에 끼어들지 않도록 가짜로 바꿈
    @MockitoBean RentalScheduler rentalScheduler;

    // - 회원 1은 관리자, 회원 2~11은 구독 중인 일반 회원(SILVER, 주 3회). 상품 1~6은 모두 대여 가능
    @BeforeEach void seed() {
        new ResourceDatabasePopulator(new FileSystemResource("ERD/wearup_ddl.sql")).execute(dataSource);
        db.update("INSERT INTO Authority(id, grade) VALUES (1,'USER'),(2,'BRAND'),(3,'ADMIN')");
        db.update("INSERT INTO Plan(id, type, price, count) VALUES (1,'SILVER',50000,3),(2,'GOLD',70000,5)");
        for (int i = 1; i <= 11; i++) {
            db.update("INSERT INTO User(id, auth_id, username, password, name) VALUES (?,?,?,?,'이름')", i, i == 1 ? 3 : 1, i == 1 ? "admin" : "user" + i, HASH);
        }
        db.update("INSERT INTO Brand(id, auth_id, name, username, password, phone_num, approval) VALUES (1,2,'B1','brand1',?,'02','APPROVED')", HASH);
        for (int i = 1; i <= 6; i++) db.update("INSERT INTO Item(id, brand_id, name, category, item_status) VALUES (?,1,?,'상의','A')", i, "셔츠" + i);
        db.update("UPDATE User SET plan_id=1, status_plan='ACTIVE', paid_at=NOW() WHERE id > 1");
    }

    private MockHttpSession login(String username) throws Exception {
        var result = mvc.perform(post("/login").with(csrf()).param("username", username).param("password", "pw")).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).doesNotContain("error");
        return (MockHttpSession) result.getRequest().getSession();
    }
    private int num(String sql, Object... args) { return db.queryForObject(sql, Integer.class, args); }
    private LocalDate date(String sql, Object... args) { return db.queryForObject(sql, LocalDate.class, args); }
    private LocalDateTime dateTime(String sql, Object... args) { return db.queryForObject(sql, LocalDateTime.class, args); }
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
    // - 예약은 SQL로 직접 넣어 날짜 경계를 정확히 맞춤 (기간 7일, 정비 2일)
    private void confirmed(long itemId, long userId, LocalDate start) {
        db.update("INSERT INTO Reservation(user_id, item_id, start_date, end_date, blocked_until, status, created_at) "
                + "VALUES (?,?,?,?,?,'CONFIRMED',NOW())", userId, itemId, start, start.plusDays(7), start.plusDays(9));
    }

    // ---- 대여 기간과 정비

    @Test void rentingCreatesOneInUseReservationWithCleaningDays() {
        LocalDate today = KoreaTime.today();
        rentalService.rentItem(2L, 1L, address());

        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND status='IN_USE'")).isEqualTo(1);
        assertThat(date("SELECT start_date FROM Reservation WHERE item_id=1")).isEqualTo(today);
        assertThat(date("SELECT end_date FROM Reservation WHERE item_id=1")).isEqualTo(today.plusDays(7));
        assertThat(date("SELECT blocked_until FROM Reservation WHERE item_id=1")).isEqualTo(today.plusDays(9));
        // - 예약과 대여가 서로 연결되고, 반납 예정일은 마지막 날 23:59:59
        assertThat(num("SELECT COUNT(*) FROM Reservation r JOIN Rental ra ON r.rental_id = ra.id WHERE r.item_id=1")).isEqualTo(1);
        assertThat(dateTime("SELECT return_due_at FROM Rental WHERE item_id=1")).isEqualTo(today.plusDays(7).atTime(23, 59, 59));
        assertThat(date("SELECT DATE(rented_at) FROM Rental WHERE item_id=1")).isEqualTo(today);
    }

    @Test void tenMembersRentingOneItemAtOnceLeaveOneReservation() throws Exception {
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (long userId = 2; userId <= 11; userId++) tasks.add(rent(userId, 1));
        assertThat(together(tasks)).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1")).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM Rental WHERE item_id=1")).isEqualTo(1);
    }

    @Test void oneMemberRentingSixItemsAtOnceGetsOnlyPlanCount() throws Exception {
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (long itemId = 1; itemId <= 6; itemId++) tasks.add(rent(2, itemId));
        assertThat(together(tasks)).isEqualTo(3);
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE user_id=2 AND status='IN_USE'")).isEqualTo(3);
        assertThat(num("SELECT rental_cnt FROM User WHERE id=2")).isEqualTo(3);
    }

    // ---- 반납과 정비 기간

    @Test void earlyReturnClosesItemForTwoCleaningDaysThenReopens() throws Exception {
        LocalDate today = KoreaTime.today();
        rentalService.rentItem(2L, 1L, address());
        MockHttpSession brand = login("brand1");
        int rentalId = num("SELECT id FROM Rental WHERE item_id=1");

        mvc.perform(post("/brand/rental/return/" + rentalId).with(csrf()).session(brand)).andExpect(redirectedUrl("/brand/rental/list"));
        assertThat(db.queryForObject("SELECT status FROM Reservation WHERE rental_id=?", String.class, rentalId)).isEqualTo("DONE");
        assertThat(date("SELECT blocked_until FROM Reservation WHERE rental_id=?", rentalId)).isEqualTo(today.plusDays(2));

        // - 같은 날 다시 빌리면 정비 안내. 다음 날 정비 기간이 끝났다는 안내가 맞는지 날짜로 확인
        String cleaningMessage = "정비 중인 상품입니다. " + today.plusDays(3).format(MONTH_DAY) + "부터 대여할 수 있습니다.";
        assertThatThrownBy(() -> rentalService.rentItem(3L, 1L, address()))
                .isInstanceOf(RentalRejectedException.class).hasMessage(cleaningMessage);
        mvc.perform(get("/item/detail/1")).andExpect(content().string(containsString(">대여불가</span>")));

        // - 정비 마지막 날이 어제였다면 바로 빌릴 수 있음
        db.update("UPDATE Reservation SET blocked_until = CURDATE() - INTERVAL 1 DAY WHERE rental_id=?", rentalId);
        rentalService.rentItem(3L, 1L, address());
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1")).isEqualTo(2);
    }

    @Test void reservationStartingOnCleaningEdgeIsRejectedOneDayLaterIsAllowed() {
        LocalDate today = KoreaTime.today();
        confirmed(1, 11, today.plusDays(9));
        assertThatThrownBy(() -> rentalService.rentItem(2L, 1L, address()))
                .isInstanceOf(RentalRejectedException.class).hasMessage("이 기간에는 이미 예약이 있습니다.");

        db.update("UPDATE Reservation SET start_date=?, end_date=?, blocked_until=? WHERE item_id=1",
                today.plusDays(10), today.plusDays(17), today.plusDays(19));
        rentalService.rentItem(2L, 1L, address());
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND status='IN_USE'")).isEqualTo(1);
    }

    // ---- 주간 횟수

    @Test void confirmedReservationThisWeekCountsTowardsTheLimit() {
        confirmed(6, 2, KoreaTime.today().plusDays(3));
        rentalService.rentItem(2L, 1L, address());
        rentalService.rentItem(2L, 2L, address());
        assertThatThrownBy(() -> rentalService.rentItem(2L, 3L, address()))
                .isInstanceOf(RentalRejectedException.class).hasMessageContaining(LIMIT_MESSAGE);
        assertThat(num("SELECT COUNT(*) FROM Rental WHERE user_id=2")).isEqualTo(2);
    }

    @Test void confirmedReservationNextWeekDoesNotCount() {
        confirmed(6, 2, KoreaTime.today().plusDays(8));
        assertThat(reservationService.usedCount(2L, KoreaTime.today())).isZero();
        rentalService.rentItem(2L, 1L, address());
        rentalService.rentItem(2L, 2L, address());
        rentalService.rentItem(2L, 3L, address());
        assertThat(reservationService.usedCount(2L, KoreaTime.today())).isEqualTo(3);
    }

    @Test void staleRentalCntIsReplacedByThisWeekUsageWhenRenting() throws Exception {
        // - 결제 9일 전이라 이번 주는 2일 전부터. 지난주 대여 2건과 이번 주 대여 1건, 자정 작업이 빠져 rental_cnt는 3
        db.update("UPDATE User SET paid_at = NOW() - INTERVAL 9 DAY, rental_cnt = 3 WHERE id = 2");
        db.update("INSERT INTO Rental(user_id, item_id, rented_at, return_due_at, returned_at, status) VALUES "
                + "(2, 1, NOW() - INTERVAL 8 DAY, NOW() - INTERVAL 1 DAY, NOW() - INTERVAL 7 DAY, 'RETURNED'),"
                + "(2, 2, NOW() - INTERVAL 5 DAY, NOW() + INTERVAL 2 DAY, NOW() - INTERVAL 4 DAY, 'RETURNED'),"
                + "(2, 3, NOW() - INTERVAL 1 DAY, NOW() + INTERVAL 6 DAY, NULL, 'RENTED')");
        assertThat(reservationService.usedCount(2L, KoreaTime.today())).isEqualTo(1);

        // - 주문 화면은 예약 기준 횟수(3 - 1 = 2)를 보여줘야 함
        MockHttpSession user2 = login("user2");
        mvc.perform(get("/order/detail/4").session(user2)).andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"remainCnt\" value=\"2\"")));

        rentalService.rentItem(2L, 4L, address());
        rentalService.rentItem(2L, 5L, address());
        assertThatThrownBy(() -> rentalService.rentItem(2L, 6L, address()))
                .isInstanceOf(RentalRejectedException.class).hasMessageContaining(LIMIT_MESSAGE);
        assertThat(num("SELECT rental_cnt FROM User WHERE id=2")).isEqualTo(3);
    }

    // ---- 브랜드 중지

    @Test void itemPausedFromBrandFormIsRejectedUntilReEnabled() throws Exception {
        MockHttpSession brand = login("brand1");
        mvc.perform(multipart("/brand/item/update").with(csrf()).session(brand).param("id", "4").param("name", "셔츠4")
                .param("description", "설명").param("category", "상의").param("statusItem", "A").param("isAvailable", "false")).andExpect(status().isOk());
        assertThat(num("SELECT is_paused FROM Item WHERE id=4")).isEqualTo(1);
        assertThatThrownBy(() -> rentalService.rentItem(2L, 4L, address()))
                .isInstanceOf(RentalRejectedException.class).hasMessage("이미 대여 중이거나 더 이상 대여할 수 없는 상품입니다.");

        mvc.perform(multipart("/brand/item/update").with(csrf()).session(brand).param("id", "4").param("name", "셔츠4")
                .param("description", "설명").param("category", "상의").param("statusItem", "A").param("isAvailable", "true")).andExpect(status().isOk());
        assertThat(num("SELECT is_paused FROM Item WHERE id=4")).isZero();
        assertThat(num("SELECT is_available FROM Item WHERE id=4")).isEqualTo(1);
        rentalService.rentItem(2L, 4L, address());
        assertThat(num("SELECT COUNT(*) FROM Rental WHERE item_id=4 AND returned_at IS NULL")).isEqualTo(1);
    }

    @Test void pausingWhileRentedStaysClosedAfterReturn() throws Exception {
        rentalService.rentItem(2L, 1L, address());
        MockHttpSession brand = login("brand1");
        mvc.perform(multipart("/brand/item/update").with(csrf()).session(brand).param("id", "1").param("name", "셔츠1")
                .param("description", "설명").param("category", "상의").param("statusItem", "A").param("isAvailable", "false")).andExpect(status().isOk());
        assertThat(num("SELECT is_paused FROM Item WHERE id=1")).isEqualTo(1);
        assertThat(num("SELECT is_available FROM Item WHERE id=1")).isZero();

        mvc.perform(post("/brand/rental/return/" + num("SELECT id FROM Rental WHERE item_id=1")).with(csrf()).session(brand));
        assertThat(num("SELECT is_available FROM Item WHERE id=1")).isZero();
    }

    @Test void savingRentedItemWithPreselectedValueDoesNotPauseIt() throws Exception {
        rentalService.rentItem(3L, 2L, address());
        MockHttpSession brand = login("brand1");
        // - 화면에서 가능이 미리 선택되어 있어야 저장해도 중지되지 않음
        String form = mvc.perform(get("/brand/item/update/2").session(brand)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(Pattern.compile("<option value=\"true\"[^>]*selected").matcher(form).find()).isTrue();

        mvc.perform(multipart("/brand/item/update").with(csrf()).session(brand).param("id", "2").param("name", "셔츠2")
                .param("description", "설명").param("category", "상의").param("statusItem", "A").param("isAvailable", "true")).andExpect(status().isOk());
        assertThat(num("SELECT is_paused FROM Item WHERE id=2")).isZero();
        assertThat(num("SELECT is_available FROM Item WHERE id=2")).isZero();

        mvc.perform(post("/brand/rental/return/" + num("SELECT id FROM Rental WHERE item_id=2")).with(csrf()).session(brand));
        assertThat(num("SELECT is_available FROM Item WHERE id=2")).isEqualTo(1);
    }

    // ---- 동시 반납과 오래된 정보

    @Test void doubleReturnAtTheSameTimeProcessesOnce() throws Exception {
        rentalService.rentItem(2L, 1L, address());
        MockHttpSession brand = login("brand1");
        int rentalId = num("SELECT id FROM Rental WHERE item_id=1");

        // - 처리 기록은 반납이 실제로 반영된 경우에만 남음
        Logger logger = (Logger) LoggerFactory.getLogger(MutationLog.class);
        Level previous = logger.getLevel();
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.setLevel(Level.INFO);
        logger.addAppender(appender);
        try {
            Callable<Boolean> ret = () -> mvc.perform(post("/brand/rental/return/" + rentalId).with(csrf()).session(brand))
                    .andReturn().getResponse().getStatus() == 302;
            assertThat(together(List.of(ret, ret))).isEqualTo(2);
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previous);
        }
        long returns = appender.list.stream()
                .filter(e -> e.getFormattedMessage().contains("action=RETURN resource=RENTAL resourceId=" + rentalId)).count();
        assertThat(returns).isEqualTo(1);
        assertThat(num("SELECT is_available FROM Item WHERE id=1")).isEqualTo(1);
    }

    @Test void renterWaitingOnItemLockSeesReservationMadeBeforeLockReleased() throws Exception {
        LocalDate today = KoreaTime.today();
        // - 다른 트랜잭션이 상품을 잠그고 겹치는 예약을 넣은 뒤 커밋
        try (Connection holder = dataSource.getConnection()) {
            holder.setAutoCommit(false);
            try (var lock = holder.createStatement(); var rs = lock.executeQuery("SELECT id FROM Item WHERE id=1 FOR UPDATE")) {
                rs.next();
                try (var insert = holder.createStatement()) {
                    insert.executeUpdate("INSERT INTO Reservation(user_id, item_id, start_date, end_date, blocked_until, status, created_at) "
                            + "VALUES (11, 1, '" + today.plusDays(3) + "', '" + today.plusDays(10) + "', '" + today.plusDays(12) + "', 'CONFIRMED', NOW())");
                }
                ExecutorService pool = Executors.newSingleThreadExecutor();
                try {
                    Future<String> renter = pool.submit(() -> {
                        try { rentalService.rentItem(3L, 1L, address()); return "rented"; }
                        catch (RentalRejectedException e) { return e.getMessage(); }
                    });
                    // - 대여 요청이 상품 잠금 앞에서 기다리는 상태가 보일 때까지 최대 10초 기다림
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                    while (num("SELECT COUNT(*) FROM performance_schema.data_lock_waits") == 0 && System.nanoTime() < deadline) {
                        Thread.sleep(50);
                    }
                    assertThat(num("SELECT COUNT(*) FROM performance_schema.data_lock_waits")).isPositive();
                    holder.commit();
                    assertThat(renter.get(60, TimeUnit.SECONDS)).isEqualTo("이 기간에는 이미 예약이 있습니다.");
                } finally { pool.shutdownNow(); }
            }
        }
        assertThat(num("SELECT COUNT(*) FROM Rental WHERE item_id=1")).isZero();
    }

    // ---- 마이그레이션

    @Test void migrationRunsTwiceOnOldDataAndFinishesAfterOldReturn() {
        LocalDate today = KoreaTime.today();
        // - 옛 형식: 예약 테이블과 중지 컬럼이 없음
        db.execute("DROP TABLE Reservation");
        db.execute("ALTER TABLE Item DROP COLUMN is_paused");
        db.update("UPDATE Item SET is_available = false WHERE id IN (1, 3, 5, 6)");
        db.update("INSERT INTO Rental(user_id, item_id, rented_at, return_due_at, returned_at, status) VALUES "
                + "(2, 1, NOW() - INTERVAL 1 DAY, NOW() + INTERVAL 6 DAY, NULL, 'RENTED'),"
                + "(3, 2, NOW() - INTERVAL 10 DAY, NOW() - INTERVAL 3 DAY, NOW() - INTERVAL 2 DAY, 'RETURNED'),"
                + "(4, 5, NOW() - INTERVAL 9 DAY, NOW() - INTERVAL 2 DAY, NULL, 'OVERDUE'),"
                + "(5, 6, NOW(), NOW() + INTERVAL 7 DAY, NULL, 'RENTED')");
        int rentalA = num("SELECT id FROM Rental WHERE item_id=1");

        ResourceDatabasePopulator migration = new ResourceDatabasePopulator(new FileSystemResource("ERD/migration/phase7_reservations.sql"));
        migration.execute(dataSource);

        // - 첫 실행: 반납 전 대여 3건에 사용 중 예약, 브랜드가 중지해 둔 상품 3번만 중지
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE status='IN_USE'")).isEqualTo(3);
        assertThat(num("SELECT COUNT(*) FROM Reservation")).isEqualTo(3);
        assertThat(date("SELECT blocked_until FROM Reservation WHERE item_id=1")).isEqualTo(today.plusDays(8));
        assertThat(date("SELECT blocked_until FROM Reservation WHERE item_id=5")).isEqualTo(today.plusDays(2));
        assertThat(date("SELECT blocked_until FROM Reservation WHERE item_id=6")).isEqualTo(today.plusDays(9));
        assertThat(num("SELECT is_paused FROM Item WHERE id=3")).isEqualTo(1);
        assertThat(num("SELECT is_available FROM Item WHERE id=3")).isZero();
        assertThat(num("SELECT COUNT(*) FROM Item WHERE is_paused = true")).isEqualTo(1);
        assertThat(num("SELECT is_available FROM Item WHERE id=1")).isZero();

        // - 두 번째 실행: 결과가 같음
        migration.execute(dataSource);
        assertThat(num("SELECT COUNT(*) FROM Reservation")).isEqualTo(3);
        assertThat(date("SELECT blocked_until FROM Reservation WHERE item_id=1")).isEqualTo(today.plusDays(8));
        assertThat(num("SELECT COUNT(*) FROM Item WHERE is_paused = true")).isEqualTo(1);

        // - 대여 중인데 대여 가능으로 남은 상품(4번)은 실행하면 대여 불가로 맞춰짐
        db.update("INSERT INTO Rental(user_id, item_id, rented_at, return_due_at, returned_at, status) VALUES "
                + "(6, 4, NOW(), NOW() + INTERVAL 7 DAY, NULL, 'RENTED')");
        assertThat(num("SELECT is_available FROM Item WHERE id=4")).isEqualTo(1);

        // - 구버전에서 반납하면 예약은 끝나지 않은 채 남음. 다시 실행하면 정비 기간으로 정리
        db.update("UPDATE Rental SET returned_at = NOW(), status = 'RETURNED' WHERE id=?", rentalA);
        db.update("UPDATE Item SET is_available = true WHERE id = 1");
        migration.execute(dataSource);
        assertThat(db.queryForObject("SELECT status FROM Reservation WHERE rental_id=?", String.class, rentalA)).isEqualTo("DONE");
        assertThat(date("SELECT blocked_until FROM Reservation WHERE rental_id=?", rentalA)).isEqualTo(today.plusDays(2));
        assertThatThrownBy(() -> rentalService.rentItem(3L, 1L, address())).isInstanceOf(RentalRejectedException.class);
        assertThat(num("SELECT is_available FROM Item WHERE id=4")).isZero();
    }

    // ---- 시각

    @Test void connectionsUseKoreanTimeForNow() {
        assertThat(env.getProperty("spring.datasource.hikari.connection-init-sql")).isEqualTo("SET time_zone = '+09:00'");
        assertThat(num("SELECT TIMESTAMPDIFF(HOUR, UTC_TIMESTAMP(), NOW())")).isEqualTo(9);
    }
}
