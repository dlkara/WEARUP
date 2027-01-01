package com.lec.spring.phase7;

import com.lec.spring.domain.User;
import com.lec.spring.service.*;
import com.lec.spring.domain.Brand;
import com.lec.spring.scheduler.RentalScheduler;
import org.mockito.Mockito;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import com.lec.spring.util.KoreaTime;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import com.lec.spring.config.PrincipalBrandDetails;
import com.lec.spring.config.PrincipalUserDetails;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * - 날짜 예약(달력, 예약, 취소, 시작 작업, 중지·삭제 연동)을 실제 MySQL에서 확인
 * - 기본 데이터는 ReservationBaseTest와 같음: 회원 2~11은 SILVER(주 3회), 상품 1~6은 대여 가능
 * - 이름이 wearup_verify인 DB만 허용 (테스트마다 테이블을 다시 만듦)
 */
@EnabledIfEnvironmentVariable(named = "WEARUP_VERIFY_DB_URL", matches = "jdbc:mysql://(localhost|127\\.0\\.0\\.1)(:\\d+)?/wearup_verify([?].*)?")
@SpringBootTest
@AutoConfigureMockMvc
class DateBookingTest {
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
    @Autowired DataSource dataSource;
    @Autowired RentalService rentalService;
    @Autowired ReservationService reservationService;
    @Autowired ItemService itemService;
    @Autowired BrandService brandService;
    @Autowired UserService userService;
    // - 매분 도는 시작 작업이 테스트 사이에 끼어들지 않도록 가짜로 바꿈. 시작은 테스트가 직접 부름
    @MockitoBean RentalScheduler rentalScheduler;
    // - 철회 화면의 경쟁 상황을 흉내 낼 때만 스텁하고, 끝나면 원래대로 되돌림
    @MockitoSpyBean RentalService rentalSpy;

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

    // ---- 도우미

    private static User address() { return User.builder().zipcode("1").address("서울").addressDetail("1호").phoneNum("010-1").build(); }
    private MockHttpSession login(String username) throws Exception {
        var result = mvc.perform(post("/login").with(csrf()).param("username", username).param("password", "pw")).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).doesNotContain("error");
        return (MockHttpSession) result.getRequest().getSession();
    }
    private int num(String sql, Object... args) { return db.queryForObject(sql, Integer.class, args); }
    private String text(String sql, Object... args) { return db.queryForObject(sql, String.class, args); }
    private LocalDate date(String sql, Object... args) { return db.queryForObject(sql, LocalDate.class, args); }
    private void reserve(long userId, long itemId, LocalDate start) { reservationService.reserve(userId, itemId, start, address()); }
    private void confirmed(long itemId, long userId, LocalDate start) {
        db.update("INSERT INTO Reservation(user_id, item_id, start_date, end_date, blocked_until, status, created_at) "
                + "VALUES (?,?,?,?,?,'CONFIRMED',NOW())", userId, itemId, start, start.plusDays(7), start.plusDays(9));
    }
    private long reservationId(long userId, long itemId, LocalDate start) {
        return db.queryForObject("SELECT id FROM Reservation WHERE user_id=? AND item_id=? AND start_date=? AND status='CONFIRMED'",
                Long.class, userId, itemId, start);
    }
    // - 모든 작업을 같은 순간에 시작하고 성공(true)한 수를 반환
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
    private static int countOf(String html, String needle) { return html.split(Pattern.quote(needle), -1).length - 1; }
    // - 달력이 허용한 날은 예약이 되고 막힌 날(빈 날이 아닌 날 포함)은 거절되는지 다음 날부터 구독 마지막 날까지 확인
    private void assertCalendarAgreesWithReserve(long itemId, long userId) {
        ReservationService.Calendar calendar = reservationService.calendar(itemId, userId);
        for (LocalDate d = calendar.today().plusDays(1); !d.isAfter(calendar.lastDay()); d = d.plusDays(1)) {
            boolean free = !calendar.unavailable().contains(d) && !calendar.quotaFull().contains(d);
            boolean accepted;
            try {
                reserve(userId, itemId, d);
                accepted = true;
                db.update("UPDATE Reservation SET status = 'CANCELLED', cancel_reason = 'USER' "
                        + "WHERE user_id = ? AND item_id = ? AND start_date = ? AND status = 'CONFIRMED'", userId, itemId, d);
            } catch (RentalRejectedException e) {
                accepted = false;
            }
            assertThat(accepted).as("item %s member %s day %s", itemId, userId, d).isEqualTo(free);
        }
    }
    private Callable<Boolean> book(long userId, long itemId, LocalDate start) {
        return () -> {
            try { reserve(userId, itemId, start); return true; }
            catch (RentalRejectedException e) { return false; }
        };
    }

    // ---- 예약 구간 경계

    @Test void reservingTodayIsRefused() {
        assertThatThrownBy(() -> reserve(2, 1, KoreaTime.today()))
                .isInstanceOf(RentalRejectedException.class).hasMessage("오늘 이후 날짜만 예약할 수 있습니다.");
    }

    @Test void lastSubscriptionDayIsAcceptedAndTheDayAfterIsRefused() {
        LocalDate today = KoreaTime.today();
        reserve(2, 1, today.plusDays(27));
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND status='CONFIRMED'")).isEqualTo(1);
        assertThatThrownBy(() -> reserve(3, 2, today.plusDays(28)))
                .isInstanceOf(RentalRejectedException.class).hasMessageStartingWith("구독이 끝나는");
    }

    @Test void overlapEdgesAtBothEnds() {
        LocalDate today = KoreaTime.today();
        // - 구독 마지막 날이 넉넉하도록 결제일을 5일 전으로 (마지막 날 = 오늘+22)
        db.update("UPDATE User SET paid_at = NOW() - INTERVAL 5 DAY WHERE id = 2");
        LocalDate s = today.plusDays(12);
        confirmed(1, 11, s);   // 대여 s~s+7, 정비 s+9까지 막힘
        // - 새 예약의 막힘 구간(시작일~시작일+9)이 s와 겹치면 거절
        assertThatThrownBy(() -> reserve(2, 1, s.minusDays(9)))
                .isInstanceOf(RentalRejectedException.class).hasMessage("이 기간에는 이미 예약이 있습니다.");
        reserve(2, 1, s.minusDays(10));   // 시작일+9가 s 바로 전날이면 허용
        // - 위쪽 끝: 새 시작일+9가 s와 겹치면(시작일이 s+9) 거절, 시작일이 s+10이면 허용
        assertThatThrownBy(() -> reserve(2, 1, s.plusDays(9)))
                .isInstanceOf(RentalRejectedException.class).hasMessage("이 기간에는 이미 예약이 있습니다.");
        reserve(2, 1, s.plusDays(10));    // 정비가 끝난 다음 날부터는 허용
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND status='CONFIRMED'")).isEqualTo(3);
    }

    @Test void tenMembersBookingOneDateLeaveOneReservation() throws Exception {
        LocalDate day = KoreaTime.today().plusDays(3);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (long userId = 2; userId <= 11; userId++) tasks.add(book(userId, 1, day));
        assertThat(together(tasks)).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND status='CONFIRMED'")).isEqualTo(1);
    }

    @Test void staggeredBookingsNeverOverlap() throws Exception {
        LocalDate today = KoreaTime.today();
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (long userId = 2; userId <= 11; userId++) tasks.add(book(userId, 1, today.plusDays(userId - 1)));
        int succeeded = together(tasks);
        assertThat(succeeded).isPositive();
        // - 같은 상품의 확정 예약끼리 막힘 구간이 겹치는 쌍이 없어야 함
        assertThat(num("SELECT COUNT(*) FROM Reservation a JOIN Reservation b ON a.item_id = b.item_id AND a.id < b.id "
                + "WHERE a.status = 'CONFIRMED' AND b.status = 'CONFIRMED' "
                + "AND a.start_date <= b.blocked_until AND b.start_date <= a.blocked_until")).isZero();
    }

    @Test void oneMemberBookingSixItemsForOneWeekGetsPlanCount() throws Exception {
        LocalDate day = KoreaTime.today().plusDays(3);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (long itemId = 1; itemId <= 6; itemId++) tasks.add(book(2, itemId, day));
        assertThat(together(tasks)).isEqualTo(3);
        assertThat(reservationService.usedCount(2L, day)).isEqualTo(3);
    }

    @Test void nextWeekQuotaIsIndependent() {
        LocalDate today = KoreaTime.today();
        reserve(2, 1, today.plusDays(3));
        reserve(2, 2, today.plusDays(3));
        reserve(2, 3, today.plusDays(3));
        assertThatThrownBy(() -> reserve(2, 4, today.plusDays(3)))
                .isInstanceOf(RentalRejectedException.class).hasMessageContaining("대여할 수 없습니다.");
        // - 다음 주 날짜는 이번 주 횟수와 따로 셈
        reserve(2, 4, today.plusDays(10));
        assertThat(reservationService.usedCount(2L, today.plusDays(10))).isEqualTo(1);
        assertThat(reservationService.usedCount(2L, today.plusDays(3))).isEqualTo(3);
    }

    // ---- 취소

    @Test void onlyTheOwnerCanCancelAndBrandAccountsAreRefused() throws Exception {
        LocalDate day = KoreaTime.today().plusDays(5);
        reserve(2, 1, day);
        long id = reservationId(2, 1, day);

        mvc.perform(post("/user/reservations/" + id + "/cancel").with(csrf()).session(login("user3")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/user/reservations/" + id + "/cancel").with(csrf()).session(login("brand1")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/user/reservations/9999/cancel").with(csrf()).session(login("user2")))
                .andExpect(status().isNotFound());
        assertThat(text("SELECT status FROM Reservation WHERE id=?", id)).isEqualTo("CONFIRMED");

        mvc.perform(post("/user/reservations/" + id + "/cancel").with(csrf()).session(login("user2")))
                .andExpect(redirectedUrl("/user/reservations"));
        assertThat(text("SELECT status FROM Reservation WHERE id=?", id)).isEqualTo("CANCELLED");
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE id=?", id)).isEqualTo("USER");
    }

    @Test void cancelOnStartDayIsRefusedAndStaysConfirmed() throws Exception {
        LocalDate today = KoreaTime.today();
        confirmed(1, 2, today);
        long id = reservationId(2, 1, today);
        mvc.perform(post("/user/reservations/" + id + "/cancel").with(csrf()).session(login("user2")))
                .andExpect(flash().attribute("error", "이미 시작됐거나 취소된 예약입니다."));
        assertThat(text("SELECT status FROM Reservation WHERE id=?", id)).isEqualTo("CONFIRMED");
    }

    @Test void cancellingGivesBackTheWeekCount() throws Exception {
        LocalDate day = KoreaTime.today().plusDays(3);
        reserve(2, 1, day);
        reserve(2, 2, day);
        reserve(2, 3, day);
        mvc.perform(post("/user/reservations/" + reservationId(2, 1, day) + "/cancel").with(csrf()).session(login("user2")))
                .andExpect(redirectedUrl("/user/reservations"));
        reserve(2, 4, day);
        assertThat(reservationService.usedCount(2L, day)).isEqualTo(3);
    }

    // ---- 시작 작업

    @Test void startJobRunTwiceConcurrentlyMakesOneRentalAndOneNotification() throws Exception {
        LocalDate today = KoreaTime.today();
        confirmed(1, 2, today);
        long id = reservationId(2, 1, today);
        List<Callable<Boolean>> tasks = List.of(
                () -> { rentalService.startDueReservations(); return true; },
                () -> { rentalService.startDueReservations(); return true; });
        assertThat(together(tasks)).isEqualTo(2);
        assertThat(text("SELECT status FROM Reservation WHERE id=?", id)).isEqualTo("IN_USE");
        assertThat(num("SELECT COUNT(*) FROM Rental WHERE item_id=1")).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM Notification WHERE dedupe_key = ?", "STARTED:" + id)).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM Notification WHERE dedupe_key LIKE 'RENT:%'")).isEqualTo(1);
    }

    @Test void pausedItemStillStartsItsConfirmedBooking() {
        LocalDate today = KoreaTime.today();
        confirmed(4, 2, today);
        db.update("UPDATE Item SET is_paused = 1 WHERE id = 4");
        rentalService.startDueReservations();
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=4 AND status='IN_USE'")).isEqualTo(1);
        assertThat(num("SELECT is_available FROM Item WHERE id=4")).isZero();
    }

    @Test void eachCancelReasonIsRecorded() {
        LocalDate today = KoreaTime.today();
        confirmed(6, 2, today.minusDays(8));                      // 시작일이 지나 끝남 → MISSED
        confirmed(3, 3, today);                                   // 같은 상품이 반납되지 않음 → NOT_RETURNED
        db.update("INSERT INTO Rental(user_id, item_id, rented_at, return_due_at, returned_at, status) "
                + "VALUES (5, 3, NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 1 DAY, NULL, 'OVERDUE')");
        confirmed(4, 6, today);                                   // 구독 상태가 꺼짐 → NOT_ELIGIBLE
        db.update("UPDATE User SET status_plan = 'INACTIVE' WHERE id = 6");
        confirmed(5, 7, today);                                   // 상품 삭제 → ITEM_DELETED
        db.update("UPDATE Item SET is_exist = false WHERE id = 5");

        rentalService.startDueReservations();

        assertThat(text("SELECT cancel_reason FROM Reservation WHERE item_id=6")).isEqualTo("MISSED");
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE item_id=3 AND user_id=3")).isEqualTo("NOT_RETURNED");
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE item_id=4")).isEqualTo("NOT_ELIGIBLE");
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE item_id=5")).isEqualTo("ITEM_DELETED");
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE status='CANCELLED'")).isEqualTo(4);
    }

    @Test void overdueRentalKeepsBlockingPastItsCleaningDays() {
        LocalDate today = KoreaTime.today();
        // - 기한이 지난 사용 중 예약: 원래 정비 마지막 날은 어제였지만 오늘부터 2일은 계속 막힘
        db.update("INSERT INTO Reservation(user_id, item_id, start_date, end_date, blocked_until, status, created_at) "
                + "VALUES (2, 1, ?, ?, ?, 'IN_USE', NOW())", today.minusDays(10), today.minusDays(3), today.minusDays(1));
        assertThatThrownBy(() -> reserve(3, 1, today.plusDays(2)))
                .isInstanceOf(RentalRejectedException.class).hasMessage("이 기간에는 이미 예약이 있습니다.");
        reserve(3, 1, today.plusDays(3));
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND status='CONFIRMED'")).isEqualTo(1);
    }

    @Test void lateReturnNextToABookingCapsBlockedUntil() throws Exception {
        LocalDate today = KoreaTime.today();
        rentalService.rentItem(2L, 1L, address());
        int rentalId = num("SELECT id FROM Rental WHERE item_id=1");
        confirmed(1, 11, today.plusDays(2));
        MockHttpSession brand = login("brand1");
        mvc.perform(post("/brand/rental/return/" + rentalId).with(csrf()).session(brand)).andExpect(redirectedUrl("/brand/rental/list"));
        assertThat(db.queryForObject("SELECT status FROM Reservation WHERE rental_id=?", String.class, rentalId)).isEqualTo("DONE");
        assertThat(date("SELECT blocked_until FROM Reservation WHERE rental_id=?", rentalId)).isEqualTo(today.plusDays(1));
    }

    // ---- 상품 삭제·브랜드 탈퇴·회원 탈퇴 연동

    @Test void itemDeleteBrandCloseAndWithdrawCancelTheirBookings() {
        LocalDate day = KoreaTime.today().plusDays(3);
        reserve(2, 1, day);
        reserve(3, 2, day);
        reserve(4, 3, day);
        reserve(5, 4, day);

        // - 회원 탈퇴 (상품 4의 예약만 취소)
        userService.markAsDeleted(5L);
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE user_id=5")).isEqualTo("ACCOUNT_CLOSED");

        // - 상품 삭제 (상품 1만)
        itemService.markAsNotExist(1L);
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE item_id=1")).isEqualTo("ITEM_DELETED");

        // - 브랜드 탈퇴: 남은 상품 2, 3의 예약이 취소되고 예약은 0건
        brandService.myDelete(1L);
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE item_id=2")).isEqualTo("BRAND_CLOSED");
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE item_id=3")).isEqualTo("BRAND_CLOSED");
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE status='CONFIRMED'")).isZero();
    }

    @Test void suspendingAMemberForOverdueCancelsTheirBookings() {
        LocalDate day = KoreaTime.today().plusDays(3);
        reserve(2, 3, day);
        db.update("INSERT INTO Rental(user_id, item_id, rented_at, return_due_at, returned_at, status) "
                + "VALUES (2, 1, NOW() - INTERVAL 10 DAY, NOW() - INTERVAL 3 DAY, NULL, 'OVERDUE')");
        // - 본인 상품을 연체 중인 회원을 브랜드가 정지하는 흐름 (브랜드 1 로그인 상태로 서비스 호출)
        var brand = new PrincipalBrandDetails(Brand.builder().id(1L).build(), mock(BrandService.class));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(brand, "unused", List.of()));
        try {
            userService.inactivateUser(2L);
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertThat(text("SELECT status_account FROM User WHERE id=2")).isEqualTo("INACTIVE");
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE user_id=2 AND item_id=3")).isEqualTo("ACCOUNT_CLOSED");
    }

    @Test void cancelRacingWithStartLeavesExactlyOneOutcome() throws Exception {
        LocalDate today = KoreaTime.today();
        confirmed(1, 2, today);
        long id = reservationId(2, 1, today);
        // - 시작일이 오늘이면 취소는 항상 거절됨. 동시에 들어와도 결과는 시작 하나
        Callable<Boolean> cancel = () -> {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    new PrincipalUserDetails(User.builder().id(2L).build()), "unused", List.of()));
            try { reservationService.cancel(id); return true; }
            catch (RentalRejectedException e) { return false; }
            finally { SecurityContextHolder.clearContext(); }
        };
        Callable<Boolean> start = () -> { rentalService.startDueReservations(); return true; };
        assertThat(together(List.of(cancel, start))).isEqualTo(1);
        assertThat(text("SELECT status FROM Reservation WHERE id=?", id)).isEqualTo("IN_USE");
        assertThat(num("SELECT COUNT(*) FROM Rental WHERE item_id=1")).isEqualTo(1);
    }

    // ---- 달력과 예약 판정이 같은지

    @Test void calendarAgreesWithReserveForEveryDay() throws Exception {
        LocalDate today = KoreaTime.today();
        rentalService.rentItem(2L, 1L, address());           // 오늘은 대여 중이라 막힘
        confirmed(1, 11, today.plusDays(6));

        ReservationService.Calendar calendar = reservationService.calendar(1L, 3L);
        assertThat(calendar.today()).isEqualTo(today);
        assertThat(calendar.lastDay()).isEqualTo(today.plusDays(27));
        assertThat(calendar.unavailable()).contains(today);

        for (LocalDate d = today.plusDays(1); !d.isAfter(calendar.lastDay()); d = d.plusDays(1)) {
            boolean available = !calendar.unavailable().contains(d);
            boolean accepted;
            try {
                reserve(3, 1, d);
                accepted = true;
                db.update("UPDATE Reservation SET status = 'CANCELLED' WHERE user_id = 3 AND item_id = 1 AND start_date = ?", d);
            } catch (RentalRejectedException e) {
                accepted = false;
            }
            assertThat(accepted).as("day %s", d).isEqualTo(available);
        }

        mvc.perform(get("/item/calendar/1"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("username"))))
                .andExpect(content().string(not(containsString("address"))));
    }

    // ---- 화면

    @Test void pagesRenderForMemberBrandAndAnonymous() throws Exception {
        LocalDate today = KoreaTime.today();
        mvc.perform(get("/item/detail/1")).andExpect(status().isOk()).andExpect(content().string(containsString("itemCalendar")));
        mvc.perform(get("/item/detail/1").session(login("user2"))).andExpect(status().isOk()).andExpect(content().string(containsString("itemCalendar")));
        mvc.perform(get("/user/reservations").session(login("user2"))).andExpect(status().isOk());
        mvc.perform(get("/brand/reservation/list").session(login("brand1"))).andExpect(status().isOk());
        mvc.perform(get("/user/reservations").session(login("brand1"))).andExpect(status().isForbidden());
        MockHttpSession user2 = login("user2");
        mvc.perform(get("/order/detail/1").param("startDate", today.plusDays(3).toString()).session(user2))
                .andExpect(status().isOk()).andExpect(content().string(containsString("예약 확정하기")));
        mvc.perform(get("/order/detail/1").session(user2)).andExpect(status().isOk()).andExpect(content().string(containsString("대여 확정하기")));
        mvc.perform(get("/order/detail/1").param("startDate", today.minusDays(1).toString()).session(user2))
                .andExpect(redirectedUrl("/item/detail/1"));
    }

    @Test void orderRedirectsKeepStartDateOnlyWhenGiven() throws Exception {
        LocalDate day = KoreaTime.today().plusDays(3);
        MockHttpSession user2 = login("user2");
        db.update("UPDATE User SET status_account = 'INACTIVE' WHERE id = 2");
        mvc.perform(post("/order/complete/1").with(csrf()).session(user2).param("startDate", day.toString())
                .param("phoneNum", "010-1").param("address", "서울").param("addressDetail", "1호"))
                .andExpect(redirectedUrl("/order/detail/1?startDate=" + day));
        mvc.perform(post("/order/complete/1").with(csrf()).session(user2)
                .param("phoneNum", "010-1").param("address", "서울").param("addressDetail", "1호"))
                .andExpect(redirectedUrl("/order/detail/1"));
    }

    @Test void futureOrderCreatesReservationAndShowsCompletion() throws Exception {
        LocalDate day = KoreaTime.today().plusDays(3);
        MockHttpSession user2 = login("user2");
        mvc.perform(post("/order/complete/1").with(csrf()).session(user2).param("startDate", day.toString())
                .param("phoneNum", "010-1234-5678").param("zipcode", "1").param("address", "서울").param("addressDetail", "1호"))
                .andExpect(redirectedUrl("/order/complete/1?startDate=" + day));
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE user_id=2 AND status='CONFIRMED' AND start_date=?", day)).isEqualTo(1);
        mvc.perform(get("/order/complete/1").param("startDate", day.toString()).session(user2))
                .andExpect(content().string(containsString("예약 완료")));
    }

    // ---- 시작 작업과 일괄 취소의 경쟁

    @Test void cancelAllRacingWithStartLeavesExactlyOneOutcomeEveryRound() throws Exception {
        LocalDate today = KoreaTime.today();
        for (int round = 0; round < 5; round++) {
            // - 매 회차마다 오늘 시작하는 확정 예약 하나를 새로 만듦
            db.update("DELETE FROM Reservation");
            db.update("DELETE FROM Rental");
            db.update("UPDATE Item SET is_available = true, is_paused = false WHERE id = 1");
            confirmed(1, 2, today);
            long id = reservationId(2, 1, today);

            Callable<Boolean> cancelAll = () -> { reservationService.cancelAllOfItem(1L); return true; };
            Callable<Boolean> start = () -> { rentalService.startDueReservations(); return true; };
            assertThat(together(List.of(cancelAll, start))).isEqualTo(2);

            String status = text("SELECT status FROM Reservation WHERE id=?", id);
            int rentals = num("SELECT COUNT(*) FROM Rental WHERE item_id=1");
            int rentedRows = num("SELECT COUNT(*) FROM Rental WHERE item_id=1 AND status='RENTED'");
            if ("IN_USE".equals(status)) {
                assertThat(rentals).as("round %s", round).isEqualTo(1);
                assertThat(rentedRows).as("round %s", round).isEqualTo(1);
            } else {
                assertThat(status).as("round %s", round).isEqualTo("CANCELLED");
                assertThat(text("SELECT cancel_reason FROM Reservation WHERE id=?", id)).as("round %s", round).isEqualTo("ITEM_DELETED");
                assertThat(rentals).as("round %s", round).isZero();
                assertThat(rentedRows).as("round %s", round).isZero();
            }
        }
    }

    // ---- 달력과 예약 판정: fixture별

    @Test void calendarMatchesReserveNextToAnotherMembersBooking() {
        LocalDate today = KoreaTime.today();
        confirmed(1, 11, today.plusDays(6));
        assertCalendarAgreesWithReserve(1L, 3L);
    }

    @Test void calendarMatchesReserveNextToCleaningDoneRental() {
        LocalDate today = KoreaTime.today();
        // - 어제 반납이 아니라 정비 중인 대여(DONE): 오늘부터 2일 뒤까지 막힘
        db.update("INSERT INTO Reservation(user_id, item_id, start_date, end_date, blocked_until, status, created_at) "
                + "VALUES (4, 2, ?, ?, ?, 'DONE', NOW())", today.minusDays(7), today, today.plusDays(2));
        ReservationService.Calendar calendar = reservationService.calendar(2L, 3L);
        assertThat(calendar.unavailable()).contains(today.plusDays(2)).doesNotContain(today.plusDays(3));
        assertCalendarAgreesWithReserve(2L, 3L);
    }

    @Test void calendarMatchesReserveWithOverdueRentalStillInUse() {
        LocalDate today = KoreaTime.today();
        // - 기한이 지난 사용 중 예약은 오늘부터 정비 2일까지 계속 막힘
        db.update("INSERT INTO Reservation(user_id, item_id, start_date, end_date, blocked_until, status, created_at) "
                + "VALUES (5, 3, ?, ?, ?, 'IN_USE', NOW())", today.minusDays(10), today.minusDays(3), today.minusDays(1));
        ReservationService.Calendar calendar = reservationService.calendar(3L, 3L);
        assertThat(calendar.unavailable()).contains(today, today.plusDays(2)).doesNotContain(today.plusDays(3));
        assertCalendarAgreesWithReserve(3L, 3L);
    }

    @Test void calendarMatchesReserveWhenWeekIsFullAndMarksQuotaDays() throws Exception {
        LocalDate today = KoreaTime.today();
        // - 회원 3이 이번 주(오늘+14~20) 구독 횟수 3회를 다 씀. 다른 상품에 잡아 둔 예약
        confirmed(5, 3, today.plusDays(15));
        confirmed(6, 3, today.plusDays(16));
        confirmed(2, 3, today.plusDays(17));

        ReservationService.Calendar calendar = reservationService.calendar(4L, 3L);
        assertThat(calendar.quotaFull()).contains(today.plusDays(15), today.plusDays(20))
                .doesNotContain(today.plusDays(21), today.plusDays(13));
        // - 횟수 소진 날은 막힌 날(unavailable)에 들어가지 않음
        assertThat(calendar.unavailable()).doesNotContainAnyElementsOf(calendar.quotaFull());
        assertCalendarAgreesWithReserve(4L, 3L);

        mvc.perform(get("/item/calendar/4").session(login("user3")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"quotaFull\":[")))
                .andExpect(content().string(containsString("\"" + today.plusDays(15) + "\"")));
    }

    @Test void pausedItemIsAllUnavailableAndReserveRefusesEveryDay() {
        LocalDate today = KoreaTime.today();
        db.update("UPDATE Item SET is_paused = 1 WHERE id = 6");
        ReservationService.Calendar calendar = reservationService.calendar(6L, 3L);
        assertThat(calendar.unavailable()).hasSize(28);
        assertThat(calendar.quotaFull()).isEmpty();
        assertCalendarAgreesWithReserve(6L, 3L);
    }

    @Test void activeMemberWithoutPlanSeesAnonymousCalendarAndSuspendedMemberSeesNone() {
        LocalDate today = KoreaTime.today();
        confirmed(1, 11, today.plusDays(6));
        db.update("UPDATE User SET plan_id = NULL, paid_at = NULL WHERE id = 3");
        ReservationService.Calendar anonymous = reservationService.calendar(1L, null);
        ReservationService.Calendar noPlan = reservationService.calendar(1L, 3L);
        assertThat(noPlan).isEqualTo(anonymous);
        assertThat(noPlan.lastDay()).isEqualTo(today.plusDays(27));

        db.update("UPDATE User SET status_account = 'INACTIVE' WHERE id = 4");
        ReservationService.Calendar suspended = reservationService.calendar(1L, 4L);
        assertThat(suspended.unavailable()).hasSize(28);
        assertThat(suspended.quotaFull()).isEmpty();
    }

    // ---- 화면에 실제 데이터가 있을 때

    @Test void memberReservationListShowsCancelFormForUpcomingAndReasonForCancelled() throws Exception {
        LocalDate day = KoreaTime.today().plusDays(5);
        reserve(2, 1, day);
        long upcoming = reservationId(2, 1, day);
        reserve(2, 2, day.plusDays(1));
        long cancelled = reservationId(2, 2, day.plusDays(1));
        MockHttpSession user2 = login("user2");
        mvc.perform(post("/user/reservations/" + cancelled + "/cancel").with(csrf()).session(user2))
                .andExpect(redirectedUrl("/user/reservations"));

        mvc.perform(get("/user/reservations").session(user2))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("action=\"/user/reservations/" + upcoming + "/cancel\"")))
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andExpect(content().string(containsString("회원이 취소함")))
                .andExpect(content().string(containsString("예약 확정")));
    }

    @Test void brandReservationListShowsOneRow() throws Exception {
        reserve(2, 1, KoreaTime.today().plusDays(5));
        mvc.perform(get("/brand/reservation/list").session(login("brand1")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<td>user2</td>")))
                .andExpect(content().string(containsString("<td>셔츠1</td>")))
                .andExpect(content().string(not(containsString("예약이 없습니다."))));
    }

    @Test void suspendedMemberOnRentedItemSeesOnlyAccountSuspended() throws Exception {
        rentalService.rentItem(3L, 1L, address());
        MockHttpSession user2 = login("user2");
        db.update("UPDATE User SET status_account = 'INACTIVE' WHERE id = 2");
        String html = mvc.perform(get("/item/detail/1").session(user2)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(countOf(html, "class=\"rental-btn")).isEqualTo(1);
        assertThat(html).contains(">계정 정지됨</button>").doesNotContain(">대여 불가</button>").doesNotContain("id=\"rentBtn\"");
    }

    // ---- 알림

    @Test void itemDeletionNotifiesMemberAndMemberCancelNotifiesBrand() throws Exception {
        LocalDate day = KoreaTime.today().plusDays(3);
        reserve(2, 1, day);
        long id = reservationId(2, 1, day);
        itemService.markAsNotExist(1L);
        assertThat(num("SELECT COUNT(*) FROM Notification WHERE user_id = 2 AND dedupe_key = ?", "CANCELLED:" + id)).isEqualTo(1);

        reserve(3, 2, day);
        long id2 = reservationId(3, 2, day);
        mvc.perform(post("/user/reservations/" + id2 + "/cancel").with(csrf()).session(login("user3")))
                .andExpect(redirectedUrl("/user/reservations"));
        assertThat(num("SELECT COUNT(*) FROM Notification WHERE brand_id = 1 AND dedupe_key = ?", "CANCEL:" + id2)).isEqualTo(1);
    }

    @Test void notReturnedAtStartNotifiesMemberAndBrand() {
        LocalDate today = KoreaTime.today();
        confirmed(1, 2, today);
        long id = reservationId(2, 1, today);
        db.update("INSERT INTO Rental(user_id, item_id, rented_at, return_due_at, returned_at, status) "
                + "VALUES (5, 1, NOW() - INTERVAL 2 DAY, NOW() - INTERVAL 1 DAY, NULL, 'OVERDUE')");
        rentalService.startDueReservations();
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE id=?", id)).isEqualTo("NOT_RETURNED");
        assertThat(num("SELECT COUNT(*) FROM Notification WHERE user_id = 2 AND dedupe_key = ?", "CANCELLED:" + id)).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM Notification WHERE brand_id = 1 AND dedupe_key = ?", "CANCEL:" + id)).isEqualTo(1);
    }

    @Test void notEligibleWhenWeeklyCountIsUsedUpAtStart() {
        LocalDate today = KoreaTime.today();
        confirmed(1, 2, today);
        long id = reservationId(2, 1, today);
        // - 이번 주 대여 3건을 직접 넣어 구독 횟수를 다 씀
        for (int itemId = 2; itemId <= 4; itemId++) {
            db.update("INSERT INTO Rental(user_id, item_id, rented_at, return_due_at, returned_at, status) "
                    + "VALUES (2, ?, NOW(), NOW() + INTERVAL 7 DAY, NOW(), 'RETURNED')", itemId);
        }
        rentalService.startDueReservations();
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE id=?", id)).isEqualTo("NOT_ELIGIBLE");
        assertThat(num("SELECT COUNT(*) FROM Rental WHERE item_id=1")).isZero();
    }

    // ---- 탈퇴·수정·날짜 경계

    @Test void withdrawalRefusedWhileRentingKeepsAccountAndBookings() {
        rentalService.rentItem(2L, 1L, address());
        reserve(2, 3, KoreaTime.today().plusDays(5));
        assertThatThrownBy(() -> userService.markAsDeleted(2L))
                .isInstanceOf(RentalRejectedException.class).hasMessage("대여 중인 아이템이 있어 탈퇴할 수 없습니다.");
        assertThat(text("SELECT status_account FROM User WHERE id=2")).isEqualTo("ACTIVE");
        assertThat(text("SELECT status FROM Reservation WHERE user_id=2 AND item_id=3")).isEqualTo("CONFIRMED");
    }

    @Test void withdrawControllerRaceShowsSameMessageAndStaysLoggedIn() throws Exception {
        rentalService.rentItem(2L, 1L, address());
        MockHttpSession user2 = login("user2");
        // - 화면에서 대여 여부를 확인한 뒤 대여가 생긴 상황: 확인은 통과하고 탈퇴 단계에서 거절됨
        Mockito.doReturn(0).when(rentalSpy).countActiveRentalsByUserId(2L);
        try {
            mvc.perform(post("/user/withdraw").with(csrf()).session(user2))
                    .andExpect(redirectedUrl("/user/mypage/detail"))
                    .andExpect(flash().attribute("error", "대여 중인 아이템이 있어 탈퇴할 수 없습니다."));
        } finally {
            Mockito.reset(rentalSpy);
        }
        assertThat(text("SELECT status_account FROM User WHERE id=2")).isEqualTo("ACTIVE");
        mvc.perform(get("/user/mypage/detail").session(user2)).andExpect(status().isOk());
    }

    @Test void brandUpdateWithIsExistFalseKeepsTheItem() throws Exception {
        MockHttpSession brand = login("brand1");
        mvc.perform(multipart("/brand/item/update").with(csrf()).session(brand).param("id", "4").param("name", "셔츠4")
                .param("description", "설명").param("category", "상의").param("statusItem", "A")
                .param("isAvailable", "true").param("isExist", "false")).andExpect(status().isOk());
        assertThat(num("SELECT is_exist FROM Item WHERE id=4")).isEqualTo(1);
    }

    @Test void extremeOrPastStartDateRedirectsToItemInsteadOfFailing() throws Exception {
        LocalDate today = KoreaTime.today();
        MockHttpSession user2 = login("user2");
        mvc.perform(get("/order/detail/1").param("startDate", "+999999999-12-31").session(user2))
                .andExpect(redirectedUrl("/item/detail/1"))
                .andExpect(flash().attribute("rentalError", "선택할 수 없는 날짜입니다."));
        mvc.perform(post("/order/complete/1").with(csrf()).session(user2).param("startDate", "+999999999-12-31")
                .param("phoneNum", "010-1234-5678").param("zipcode", "1").param("address", "서울").param("addressDetail", "1호"))
                .andExpect(redirectedUrl("/item/detail/1"))
                .andExpect(flash().attribute("rentalError", "선택할 수 없는 날짜입니다."));
        var past = mvc.perform(post("/order/complete/1").with(csrf()).session(user2).param("startDate", today.minusDays(1).toString())
                .param("phoneNum", "010-1234-5678").param("zipcode", "1").param("address", "서울").param("addressDetail", "1호"))
                .andExpect(redirectedUrl("/item/detail/1"))
                .andExpect(flash().attribute("rentalError", "지난 날짜는 선택할 수 없습니다.")).andReturn();
        // - 돌아온 상품 화면에 거절 이유가 보여야 함. 앞선 주문의 알림이 섞이지 않게 새 로그인 세션으로 확인
        String html = mvc.perform(get("/item/detail/1").session(login("user2")).flashAttrs(past.getFlashMap()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(html).contains("alert-error").contains("지난 날짜는 선택할 수 없습니다.");
    }

    @Test void quotaFullAndRejectedOrdersRedirectBackKeepingStartDate() throws Exception {
        LocalDate day = KoreaTime.today().plusDays(3);
        MockHttpSession user2 = login("user2");
        reserve(11, 5, day);   // 회원 11이 상품 5를 먼저 예약
        mvc.perform(post("/order/complete/5").with(csrf()).session(user2).param("startDate", day.toString())
                .param("phoneNum", "010-1234-5678").param("zipcode", "1").param("address", "서울").param("addressDetail", "1호"))
                .andExpect(redirectedUrl("/order/detail/5?startDate=" + day))
                .andExpect(flash().attribute("rentalError", "이 기간에는 이미 예약이 있습니다."));

        reserve(2, 1, day);
        reserve(2, 2, day);
        reserve(2, 3, day);
        mvc.perform(post("/order/complete/4").with(csrf()).session(user2).param("startDate", day.toString())
                .param("phoneNum", "010-1234-5678").param("zipcode", "1").param("address", "서울").param("addressDetail", "1호"))
                .andExpect(redirectedUrl("/order/detail/4?startDate=" + day))
                .andExpect(flash().attribute("rentalCntError", "대여 가능 횟수는 모두 소진했습니다."));
    }

}
