package com.lec.spring.phase7;

import com.lec.spring.config.PrincipalBrandDetails;
import com.lec.spring.config.PrincipalUserDetails;
import com.lec.spring.domain.Brand;
import com.lec.spring.domain.Item;
import com.lec.spring.domain.User;
import com.lec.spring.scheduler.RentalScheduler;
import com.lec.spring.service.*;
import com.lec.spring.util.KoreaTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * - 상품 예약 대기(신청, 차례 배정, 수락·거절, 만료, 달력, 화면)를 실제 MySQL에서 확인
 * - 기본 데이터는 DateBookingTest와 같음: 회원 2~11은 SILVER(주 3회), 상품 1~6은 대여 가능, 브랜드 1
 * - 테스트 날짜는 오늘+3 이후로 둬서 2시간 규칙 때문에 시계에 기대지 않음 (holdExpiry만 고정 시각으로 확인)
 */
@EnabledIfEnvironmentVariable(named = "WEARUP_VERIFY_DB_URL", matches = "jdbc:mysql://(localhost|127\\.0\\.0\\.1)(:\\d+)?/wearup_verify([?].*)?")
@SpringBootTest
@AutoConfigureMockMvc
class WaitlistTest {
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
    @Autowired WaitlistService waitlistService;
    @Autowired ItemService itemService;
    @Autowired BrandService brandService;
    @Autowired UserService userService;
    // - 매분 도는 작업이 끼어들지 않도록 가짜로 바꿈. 배정·만료는 테스트가 직접 부름
    @MockitoBean RentalScheduler rentalScheduler;
    // - 배정 한 번을 실패시키는 용도. 나머지 호출은 실제 동작
    @MockitoSpyBean WaitlistAllocator allocatorSpy;

    @BeforeEach void seed() {
        new ResourceDatabasePopulator(new FileSystemResource("ERD/wearup_ddl.sql")).execute(dataSource);
        db.update("INSERT INTO Authority(id, grade) VALUES (1,'USER'),(2,'BRAND'),(3,'ADMIN')");
        db.update("INSERT INTO Plan(id, type, price, count) VALUES (1,'SILVER',50000,3),(2,'GOLD',70000,5)");
        for (int i = 1; i <= 11; i++) {
            db.update("INSERT INTO User(id, auth_id, username, password, name) VALUES (?,?,?,?,'이름')", i, i == 1 ? 3 : 1, i == 1 ? "admin" : "user" + i, HASH);
        }
        db.update("INSERT INTO Brand(id, auth_id, name, username, password, phone_num, approval) VALUES (1,2,'B1','brand1',?,'02','APPROVED')", HASH);
        for (int i = 1; i <= 6; i++) insertItem(i);
        db.update("UPDATE User SET plan_id=1, status_plan='ACTIVE', paid_at=NOW() WHERE id > 1");
    }

    @AfterEach void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    // ---- 도우미

    private void insertItem(int id) {
        db.update("INSERT INTO Item(id, brand_id, name, category, item_status) VALUES (?,1,?,'상의','A')", id, "셔츠" + id);
    }
    private static User address() { return User.builder().zipcode("1").address("서울").addressDetail("1호").phoneNum("010-1").build(); }
    private MockHttpSession login(String username) throws Exception {
        var result = mvc.perform(post("/login").with(csrf()).param("username", username).param("password", "pw")).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).doesNotContain("error");
        return (MockHttpSession) result.getRequest().getSession();
    }
    private void asUser(long id) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                new PrincipalUserDetails(User.builder().id(id).build()), "unused", List.of()));
    }
    private void asBrand(long id) {
        var brand = new PrincipalBrandDetails(Brand.builder().id(id).build(), mock(BrandService.class));
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(brand, "unused", List.of()));
    }
    private int num(String sql, Object... args) { return db.queryForObject(sql, Integer.class, args); }
    private String text(String sql, Object... args) { return db.queryForObject(sql, String.class, args); }
    private void reserve(long userId, long itemId, LocalDate start) { reservationService.reserve(userId, itemId, start, address()); }
    private void join(long userId, long itemId, LocalDate start) { waitlistService.join(userId, itemId, start); }
    private void confirmed(long itemId, long userId, LocalDate start) {
        db.update("INSERT INTO Reservation(user_id, item_id, start_date, end_date, blocked_until, status, created_at) "
                + "VALUES (?,?,?,?,?,'CONFIRMED',NOW())", userId, itemId, start, start.plusDays(7), start.plusDays(9));
    }
    private long reservationId(long userId, long itemId, LocalDate start) {
        return db.queryForObject("SELECT id FROM Reservation WHERE user_id=? AND item_id=? AND start_date=? AND status='CONFIRMED'",
                Long.class, userId, itemId, start);
    }
    private long heldId(long userId, long itemId, LocalDate start) {
        return db.queryForObject("SELECT id FROM Reservation WHERE user_id=? AND item_id=? AND start_date=? AND status='HELD'",
                Long.class, userId, itemId, start);
    }
    private long waitId(long userId, long itemId, LocalDate start) {
        return db.queryForObject("SELECT id FROM Waitlist WHERE user_id=? AND item_id=? AND start_date=? ORDER BY id DESC LIMIT 1",
                Long.class, userId, itemId, start);
    }
    private String waitStatus(long waitId) { return text("SELECT status FROM Waitlist WHERE id=?", waitId); }
    private int notifications(long userId, String dedupeKey) {
        return num("SELECT COUNT(*) FROM Notification WHERE user_id=? AND dedupe_key=?", userId, dedupeKey);
    }
    // - 상품·날짜 하나에 예약 내역을 모두 비우고 상품 1을 대여 가능 상태로
    private void resetBookings() {
        db.update("DELETE FROM Waitlist");
        db.update("DELETE FROM Reservation");
        db.update("DELETE FROM Rental");
        db.update("DELETE FROM Notification");
        db.update("UPDATE Item SET is_available = true, is_paused = false, is_exist = true WHERE id = 1");
    }
    private void addressFor(long userId) {
        db.update("UPDATE User SET phone_num='010-1', address='서울', address_detail='1호' WHERE id=?", userId);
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
    private Callable<Boolean> attempt(Runnable action) {
        return () -> {
            try { action.run(); return true; }
            catch (RentalRejectedException e) { return false; }
        };
    }
    // - 회원 한 명이 대기를 걸고, 대기 순서대로 들어온 뒤 비어 있는 날짜가 나는 흐름을 만드는 기본 장면
    // - 회원 11이 상품 1의 d에 예약 → 회원 2·3이 d에 대기 → 회원 11이 취소하면 회원 2에게 차례가 감
    private LocalDate sceneBookingWithTwoWaiters() {
        LocalDate d = KoreaTime.today().plusDays(3);
        confirmed(1, 11, d);
        join(2, 1, d);
        join(3, 1, d);
        return d;
    }
    private void cancelAs(long userId, long reservationId) {
        asUser(userId);
        reservationService.cancel(reservationId);
        SecurityContextHolder.clearContext();
    }

    // ---- 차례 유효 시간 (고정 시각)

    @Test void holdExpiryIsCappedAt24Hours() {
        assertThat(BookingRules.holdExpiry(LocalDateTime.of(2027, 1, 1, 10, 0), LocalDate.of(2027, 1, 10)))
                .isEqualTo(LocalDateTime.of(2027, 1, 2, 10, 0));
    }

    @Test void holdExpiryIsCappedAtStartMidnight() {
        assertThat(BookingRules.holdExpiry(LocalDateTime.of(2027, 1, 1, 10, 0), LocalDate.of(2027, 1, 2)))
                .isEqualTo(LocalDateTime.of(2027, 1, 2, 0, 0));
    }

    @Test void holdExpiryIsAllowedAtExactlyTwoHoursBeforeStart() {
        assertThat(BookingRules.holdExpiry(LocalDateTime.of(2027, 1, 1, 22, 0), LocalDate.of(2027, 1, 2)))
                .isEqualTo(LocalDateTime.of(2027, 1, 2, 0, 0));
    }

    @Test void holdExpiryIsNullLessThanTwoHoursBeforeStart() {
        assertThat(BookingRules.holdExpiry(LocalDateTime.of(2027, 1, 1, 22, 1), LocalDate.of(2027, 1, 2))).isNull();
    }

    // ---- 대기 신청

    @Test void joinRefusesADateThatCanBeBookedNow() {
        LocalDate d = KoreaTime.today().plusDays(3);
        assertThatThrownBy(() -> join(2, 1, d)).isInstanceOf(RentalRejectedException.class)
                .hasMessage("지금 예약할 수 있는 날짜입니다. 바로 예약해 주세요.");
    }

    @Test void joinAcceptsABlockedDate() {
        LocalDate d = KoreaTime.today().plusDays(3);
        confirmed(1, 11, d);
        join(2, 1, d);
        assertThat(num("SELECT COUNT(*) FROM Waitlist WHERE user_id=2 AND item_id=1 AND start_date=? AND status='WAITING'", d))
                .isEqualTo(1);
    }

    @Test void joinRefusesTheSameDateTwice() {
        LocalDate d = KoreaTime.today().plusDays(3);
        confirmed(1, 11, d);
        join(2, 1, d);
        assertThatThrownBy(() -> join(2, 1, d)).isInstanceOf(RentalRejectedException.class)
                .hasMessage("이미 대기 중인 날짜입니다.");
    }

    @Test void joinRefusesTheSixthOpenEntry() {
        LocalDate d = KoreaTime.today().plusDays(3);
        confirmed(1, 11, d);
        // - 시작일 d+1..d+6은 모두 d의 예약과 겹침
        for (int i = 1; i <= 5; i++) join(2, 1, d.plusDays(i));
        assertThatThrownBy(() -> join(2, 1, d.plusDays(6))).isInstanceOf(RentalRejectedException.class)
                .hasMessage("대기는 5건까지 신청할 수 있습니다.");
    }

    @Test void joinRefusesOwnBooking() {
        LocalDate d = KoreaTime.today().plusDays(3);
        // - 회원 2가 상품 1을 d에 예약. d+2는 그 예약의 대여 기간과만 겹침
        reserve(2, 1, d);
        assertThatThrownBy(() -> join(2, 1, d.plusDays(2))).isInstanceOf(RentalRejectedException.class)
                .hasMessage("이미 내 예약이나 대여가 있는 기간입니다.");
    }

    @Test void joinRefusesPausedAndDeletedItems() {
        LocalDate d = KoreaTime.today().plusDays(3);
        confirmed(1, 11, d);
        db.update("UPDATE Item SET is_paused = true WHERE id = 1");
        assertThatThrownBy(() -> join(2, 1, d)).isInstanceOf(RentalRejectedException.class)
                .hasMessage("대여를 중지한 상품입니다.");
        db.update("UPDATE Item SET is_paused = false, is_exist = false WHERE id = 1");
        assertThatThrownBy(() -> join(2, 1, d)).isInstanceOf(RentalRejectedException.class)
                .hasMessage("존재하지 않거나 삭제된 상품입니다.");
    }

    @Test void joinRefusesWithoutAPlan() {
        LocalDate d = KoreaTime.today().plusDays(3);
        confirmed(1, 11, d);
        db.update("UPDATE User SET plan_id = NULL WHERE id = 2");
        assertThatThrownBy(() -> join(2, 1, d)).isInstanceOf(RentalRejectedException.class)
                .hasMessage("구독 중인 회원만 대기할 수 있습니다.");
    }

    @Test void joinRefusesASuspendedMember() {
        LocalDate d = KoreaTime.today().plusDays(3);
        confirmed(1, 11, d);
        db.update("UPDATE User SET status_account = 'INACTIVE' WHERE id = 2");
        assertThatThrownBy(() -> join(2, 1, d)).isInstanceOf(RentalRejectedException.class)
                .hasMessage("계정 상태 때문에 대기할 수 없습니다.");
    }

    @Test void joinRefusesADateAfterTheLastSubscriptionDay() {
        LocalDate today = KoreaTime.today();
        // - 결제일이 10일 전이면 구독 마지막 날은 오늘+17
        db.update("UPDATE User SET paid_at = NOW() - INTERVAL 10 DAY WHERE id = 2");
        assertThatThrownBy(() -> join(2, 1, today.plusDays(20))).isInstanceOf(RentalRejectedException.class)
                .hasMessageStartingWith("구독이 끝나는");
    }

    @Test void joinRefusesDatesOutsideTheWindow() {
        LocalDate today = KoreaTime.today();
        assertThatThrownBy(() -> join(2, 1, today)).isInstanceOf(RentalRejectedException.class)
                .hasMessage("오늘 이후 날짜만 대기할 수 있습니다.");
        assertThatThrownBy(() -> join(2, 1, today.plusDays(28))).isInstanceOf(RentalRejectedException.class)
                .hasMessage("선택할 수 없는 날짜입니다.");
    }

    @Test void tenJoinsFromOneMemberOnDifferentItemsLeaveExactlyFive() throws Exception {
        LocalDate d = KoreaTime.today().plusDays(3);
        for (int item = 7; item <= 10; item++) insertItem(item);
        for (int item = 1; item <= 10; item++) confirmed(item, 11, d);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int item = 1; item <= 10; item++) {
            long itemId = item;
            tasks.add(attempt(() -> join(2, itemId, d)));
        }
        assertThat(together(tasks)).isEqualTo(5);
        assertThat(num("SELECT COUNT(*) FROM Waitlist WHERE user_id=2 AND status='WAITING'")).isEqualTo(5);
    }

    // ---- 차례 배정

    @Test void cancelOffersTheFirstWaiterWithAHoldAndANotification() {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));

        long held = heldId(2, 1, d);
        assertThat(text("SELECT status FROM Reservation WHERE id=?", held)).isEqualTo("HELD");
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE id=? AND hold_expires_at IS NOT NULL", held)).isEqualTo(1);
        assertThat(waitStatus(waitId(2, 1, d))).isEqualTo("OFFERED");
        assertThat(waitStatus(waitId(3, 1, d))).isEqualTo("WAITING");
        assertThat(notifications(2, "OFFER:" + held)).isEqualTo(1);
    }

    @Test void offersFollowTheOrderOfJoining() {
        LocalDate d = sceneBookingWithTwoWaiters();
        // - 먼저 들어온 회원 2가 차례를 받고, 회원 3은 그대로 대기
        cancelAs(11, reservationId(11, 1, d));
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND status='HELD' AND user_id=2")).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND status='HELD' AND user_id=3")).isZero();
    }

    @Test void ineligibleFirstWaiterIsSkippedAndStaysWaiting() {
        LocalDate d = sceneBookingWithTwoWaiters();
        db.update("UPDATE User SET status_account = 'INACTIVE' WHERE id = 2");
        cancelAs(11, reservationId(11, 1, d));
        assertThat(waitStatus(waitId(2, 1, d))).isEqualTo("WAITING");
        assertThat(waitStatus(waitId(3, 1, d))).isEqualTo("OFFERED");
    }

    @Test void waiterWhosePlanEndedBeforeTheDateIsSkipped() {
        LocalDate today = KoreaTime.today();
        LocalDate d = today.plusDays(20);
        confirmed(1, 11, today.plusDays(18));
        join(2, 1, d);
        join(3, 1, d);
        // - 회원 2는 결제일이 10일 전이 되어 구독 마지막 날이 d보다 앞섬 (구독은 아직 유효)
        db.update("UPDATE User SET paid_at = NOW() - INTERVAL 10 DAY WHERE id = 2");
        cancelAs(11, reservationId(11, 1, today.plusDays(18)));
        assertThat(waitStatus(waitId(2, 1, d))).isEqualTo("WAITING");
        assertThat(waitStatus(waitId(3, 1, d))).isEqualTo("OFFERED");
    }

    @Test void aWaiterWhoseDateStillOverlapsIsSkippedAndALaterFittingOneGetsIt() {
        LocalDate today = KoreaTime.today();
        confirmed(1, 11, today.plusDays(3));     // 막는 범위 d3~d3+9
        confirmed(1, 10, today.plusDays(14));    // 뒤쪽 예약
        join(2, 1, today.plusDays(8));           // d3와 d14 둘 다에 걸림
        join(3, 1, today.plusDays(3));           // d3에만 걸림
        cancelAs(11, reservationId(11, 1, today.plusDays(3)));
        assertThat(waitStatus(waitId(2, 1, today.plusDays(8)))).isEqualTo("WAITING");
        assertThat(waitStatus(waitId(3, 1, today.plusDays(3)))).isEqualTo("OFFERED");
    }

    @Test void twoCompatibleWaitersAreBothOfferedOnceTheirBlocksEnd() {
        LocalDate today = KoreaTime.today();
        LocalDate first = today.plusDays(3);
        LocalDate second = today.plusDays(13);
        confirmed(1, 11, first);
        confirmed(1, 10, second);
        join(2, 1, first);
        join(3, 1, second);
        cancelAs(11, reservationId(11, 1, first));
        cancelAs(10, reservationId(10, 1, second));
        assertThat(waitStatus(waitId(2, 1, first))).isEqualTo("OFFERED");
        assertThat(waitStatus(waitId(3, 1, second))).isEqualTo("OFFERED");
    }

    @Test void cancellingTheWaitRacingWithTheBookingCancelEndsConsistent() throws Exception {
        LocalDate d = KoreaTime.today().plusDays(3);
        for (int round = 0; round < 5; round++) {
            resetBookings();
            confirmed(1, 11, d);
            join(2, 1, d);
            long wait = waitId(2, 1, d);
            long booking = reservationId(11, 1, d);
            List<Callable<Boolean>> tasks = new ArrayList<>();
            tasks.add(() -> { asUser(2); try { waitlistService.cancelWaiting(wait); return true; }
                catch (RentalRejectedException e) { return false; } finally { SecurityContextHolder.clearContext(); } });
            tasks.add(() -> { asUser(11); try { reservationService.cancel(booking); return true; }
                catch (RentalRejectedException e) { return false; } finally { SecurityContextHolder.clearContext(); } });
            together(tasks);
            String wait1 = waitStatus(wait);
            int held = num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND user_id=2 AND status='HELD'");
            if ("CANCELLED".equals(wait1)) {
                assertThat(held).as("round %s", round).isZero();
            } else {
                assertThat(wait1).as("round %s", round).isEqualTo("OFFERED");
                assertThat(held).as("round %s", round).isEqualTo(1);
            }
        }
    }

    @Test void theKeyRaceWaiterAlwaysHoldsTheDateAndNoReserveSucceeds() throws Exception {
        LocalDate d = KoreaTime.today().plusDays(3);
        for (int round = 0; round < 5; round++) {
            resetBookings();
            confirmed(1, 11, d);
            join(2, 1, d);
            long booking = reservationId(11, 1, d);
            List<Callable<Boolean>> tasks = new ArrayList<>();
            tasks.add(() -> { asUser(11); try { reservationService.cancel(booking); return true; }
                catch (RentalRejectedException e) { return false; } finally { SecurityContextHolder.clearContext(); } });
            // - 회원 3~10이 같은 날짜를 동시에 예약. 취소 뒤에도 차례 보유자가 막고 있으므로 하나도 성공하지 못함
            for (long member = 3; member <= 10; member++) {
                long memberId = member;
                tasks.add(attempt(() -> reserve(memberId, 1, d)));
            }
            // - 성공한 것은 취소 하나뿐
            assertThat(together(tasks)).as("round %s", round).isEqualTo(1);
            assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND status='CONFIRMED'")).as("round %s", round).isZero();
            assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND status='HELD' AND user_id=2")).as("round %s", round).isEqualTo(1);
        }
    }

    @Test void returningARentalOffersTheWaitingDate() throws Exception {
        LocalDate today = KoreaTime.today();
        rentalService.rentItem(11L, 1L, address());
        long rentalId = num("SELECT id FROM Rental WHERE item_id=1 AND user_id=11");
        join(2, 1, today.plusDays(3));
        asBrand(1);
        try {
            rentalService.updateReturned(rentalId);
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertThat(waitStatus(waitId(2, 1, today.plusDays(3)))).isEqualTo("OFFERED");
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND user_id=2 AND status='HELD'")).isEqualTo(1);
    }

    @Test void unpausingTheItemOffersTheWaitingDate() {
        LocalDate d = KoreaTime.today().plusDays(3);
        confirmed(1, 11, d);
        join(2, 1, d);
        db.update("UPDATE Item SET is_paused = true, is_available = false WHERE id = 1");
        // - 중지 중에는 예약을 취소해도 차례를 주지 않음
        cancelAs(11, reservationId(11, 1, d));
        assertThat(waitStatus(waitId(2, 1, d))).isEqualTo("WAITING");

        Item item = itemService.detail(1L);
        item.setIsPaused(false);
        itemService.update(item);
        assertThat(waitStatus(waitId(2, 1, d))).isEqualTo("OFFERED");
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND user_id=2 AND status='HELD'")).isEqualTo(1);
    }

    // - 중지 해제 저장과 다른 회원의 동시 예약: 차례 보유자가 항상 날짜를 잡고, 예약은 하나도 성공하지 못함
    @Test void unpauseRacingWithReservesKeepsTheDateForTheWaiter() throws Exception {
        LocalDate d = KoreaTime.today().plusDays(3);
        // - 회원 12를 추가해 예약 시도 회원을 10명(3~12)으로 맞춤
        db.update("INSERT INTO User(id, auth_id, username, password, name) VALUES (12,1,'user12',?,'이름')", HASH);
        db.update("UPDATE User SET plan_id=1, status_plan='ACTIVE', paid_at=NOW() WHERE id = 12");
        for (int round = 0; round < 5; round++) {
            resetBookings();
            pausedWithFreeWaitingDate(d);
            Item unpause = itemService.detail(1L);
            unpause.setIsPaused(false);

            AtomicInteger reserved = new AtomicInteger();
            List<Callable<Boolean>> tasks = new ArrayList<>();
            tasks.add(() -> { itemService.update(unpause); return true; });
            for (long member = 3; member <= 12; member++) tasks.add(reserveAfterUnpause(reserved, member, 1, d));
            together(tasks);

            assertThat(reserved.get()).as("round %s", round).isZero();
            assertThat(waitStatus(waitId(2, 1, d))).as("round %s", round).isEqualTo("OFFERED");
            assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND user_id=2 AND status='HELD'"))
                    .as("round %s", round).isEqualTo(1);
            assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND status='CONFIRMED'"))
                    .as("round %s", round).isZero();
        }
    }

    // - 저장이 성공했는데 배정이 실패하면 중지 해제도 취소되어야 함
    @Test void failedOfferRollsBackTheUnpause() {
        LocalDate d = KoreaTime.today().plusDays(3);
        pausedWithFreeWaitingDate(d);
        Item unpause = itemService.detail(1L);
        unpause.setIsPaused(false);

        doThrow(new IllegalStateException("offer failed")).doCallRealMethod()
                .when(allocatorSpy).offerNext(any());
        assertThatThrownBy(() -> itemService.update(unpause)).isInstanceOf(IllegalStateException.class)
                .hasMessage("offer failed");

        assertThat(num("SELECT COUNT(*) FROM Item WHERE id=1 AND is_paused=true")).isEqualTo(1);
        assertThat(waitStatus(waitId(2, 1, d))).isEqualTo("WAITING");
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND status='HELD'")).isZero();
    }

    // - 상품을 중지한 상태에서 d의 대기가 남고 날짜는 비어 있음. 날짜는 중지 중 예약 취소로 비움
    private void pausedWithFreeWaitingDate(LocalDate d) {
        confirmed(1, 11, d);
        join(2, 1, d);
        db.update("UPDATE Item SET is_paused = true, is_available = false WHERE id = 1");
        cancelAs(11, reservationId(11, 1, d));
    }

    // - 중지 중이면 거절될 때까지 다시 시도 (해제 순간을 놓치지 않도록). 성공하면 wins를 올림
    private Callable<Boolean> reserveAfterUnpause(AtomicInteger wins, long memberId, long itemId, LocalDate d) {
        return () -> {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (System.nanoTime() < deadline) {
                try {
                    reserve(memberId, itemId, d);
                    wins.incrementAndGet();
                    return true;
                } catch (RentalRejectedException e) {
                    if (!"대여를 중지한 상품입니다.".equals(e.getMessage())) return false;
                    Thread.sleep(1);
                }
            }
            return false;
        };
    }

    @Test void startJobCancellationOffersTheWaitingDate() {
        LocalDate today = KoreaTime.today();
        confirmed(1, 11, today);               // 오늘 시작하는 확정 예약
        join(2, 1, today.plusDays(3));         // 그 예약의 대여 기간(오늘~오늘+9)과 겹침
        db.update("UPDATE User SET status_account = 'INACTIVE' WHERE id = 11");
        rentalService.startDueReservations();
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE user_id=11 AND item_id=1 AND status='CANCELLED'"))
                .isEqualTo("NOT_ELIGIBLE");
        assertThat(waitStatus(waitId(2, 1, today.plusDays(3)))).isEqualTo("OFFERED");
    }

    // ---- 시간 만료와 매분 작업

    @Test void expiredHoldBecomesExpiredAndTheNextWaiterIsOffered() {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);
        db.update("UPDATE Reservation SET hold_expires_at = NOW() - INTERVAL 1 MINUTE WHERE id = ?", held);

        waitlistService.sweep();

        assertThat(text("SELECT status FROM Reservation WHERE id=?", held)).isEqualTo("EXPIRED");
        assertThat(waitStatus(waitId(2, 1, d))).isEqualTo("EXPIRED");
        assertThat(waitStatus(waitId(3, 1, d))).isEqualTo("OFFERED");
        assertThat(notifications(2, "HOLDEXPIRED:" + held)).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND user_id=3 AND status='HELD'")).isEqualTo(1);
    }

    @Test void sweepTwiceOffersOnlyOnce() {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        db.update("UPDATE Reservation SET hold_expires_at = NOW() - INTERVAL 1 MINUTE WHERE status = 'HELD'");
        waitlistService.sweep();
        waitlistService.sweep();
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND user_id=3 AND status='HELD'")).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM Waitlist WHERE item_id=1 AND status='OFFERED'")).isEqualTo(1);
    }

    @Test void concurrentSweepsOfferOnlyOnce() throws Exception {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        db.update("UPDATE Reservation SET hold_expires_at = NOW() - INTERVAL 1 MINUTE WHERE status = 'HELD'");
        List<Callable<Boolean>> tasks = List.of(
                () -> { waitlistService.sweep(); return true; },
                () -> { waitlistService.sweep(); return true; });
        assertThat(together(tasks)).isEqualTo(2);
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id=1 AND user_id=3 AND status='HELD'")).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM Waitlist WHERE item_id=1 AND status='OFFERED'")).isEqualTo(1);
    }

    @Test void waitingEntriesWhoseDateHasPassedExpireInTheSweep() {
        LocalDate today = KoreaTime.today();
        LocalDate d = today.plusDays(3);
        confirmed(1, 11, d);
        join(2, 1, d);
        long wait = waitId(2, 1, d);
        db.update("UPDATE Waitlist SET start_date = ? WHERE id = ?", today.minusDays(1), wait);
        waitlistService.sweep();
        assertThat(waitStatus(wait)).isEqualTo("EXPIRED");
    }

    // ---- 수락·거절

    @Test void acceptConfirmsTheHoldCountsTheWeekAndNotifiesTheBrand() {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);
        addressFor(2);

        asUser(2);
        waitlistService.accept(held);
        SecurityContextHolder.clearContext();

        assertThat(text("SELECT status FROM Reservation WHERE id=?", held)).isEqualTo("CONFIRMED");
        assertThat(waitStatus(waitId(2, 1, d))).isEqualTo("ACCEPTED");
        assertThat(reservationService.usedCount(2L, d)).isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM Notification WHERE brand_id=1 AND dedupe_key=?", "RESERVE:" + held)).isEqualTo(1);
    }

    @Test void acceptByAnotherMemberOrABrandIsForbiddenAndAMissingIdIsNotFound() {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);
        addressFor(2);

        asUser(3);
        assertThatThrownBy(() -> waitlistService.accept(held)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        asBrand(1);
        assertThatThrownBy(() -> waitlistService.accept(held)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        asUser(2);
        assertThatThrownBy(() -> waitlistService.accept(999999L)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
        SecurityContextHolder.clearContext();
        assertThat(text("SELECT status FROM Reservation WHERE id=?", held)).isEqualTo("HELD");
    }

    @Test void acceptAfterTheHoldTimeIsRefusedBeforeTheSweepRuns() {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);
        addressFor(2);
        db.update("UPDATE Reservation SET hold_expires_at = NOW() - INTERVAL 1 MINUTE WHERE id = ?", held);

        asUser(2);
        try {
            assertThatThrownBy(() -> waitlistService.accept(held)).isInstanceOf(RentalRejectedException.class)
                    .hasMessage("이미 처리됐거나 수락 시간이 지났습니다.");
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertThat(text("SELECT status FROM Reservation WHERE id=?", held)).isEqualTo("HELD");
    }

    @Test void acceptWhenTheWeekIsFullIsRefusedAndKeepsTheHoldUntilAnotherBookingIsCancelled() {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);
        addressFor(2);
        // - 회원 2가 같은 날짜에 다른 상품 3개를 예약해 이번 주 횟수(3) 소진
        reserve(2, 2, d);
        reserve(2, 3, d);
        reserve(2, 4, d);
        long spare = reservationId(2, 4, d);

        asUser(2);
        try {
            assertThatThrownBy(() -> waitlistService.accept(held)).isInstanceOf(RentalRejectedException.class)
                    .hasMessage("이 주의 대여 횟수를 모두 사용했습니다. 다른 예약을 취소하면 시간 안에 다시 수락할 수 있습니다.");
            assertThat(text("SELECT status FROM Reservation WHERE id=?", held)).isEqualTo("HELD");
        } finally {
            SecurityContextHolder.clearContext();
        }

        cancelAs(2, spare);
        asUser(2);
        try {
            waitlistService.accept(held);
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertThat(text("SELECT status FROM Reservation WHERE id=?", held)).isEqualTo("CONFIRMED");
    }

    @Test void acceptWithoutAnAddressIsRefused() {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);
        addressFor(2);
        db.update("UPDATE User SET address = NULL WHERE id = 2");
        asUser(2);
        try {
            assertThatThrownBy(() -> waitlistService.accept(held)).isInstanceOf(RentalRejectedException.class)
                    .hasMessage("배송지와 연락처를 먼저 등록해 주세요.");
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertThat(text("SELECT status FROM Reservation WHERE id=?", held)).isEqualTo("HELD");
    }

    @Test void acceptRacingWithExpiryEndsInOneConsistentOutcome() throws Exception {
        LocalDate d = KoreaTime.today().plusDays(3);
        for (int round = 0; round < 4; round++) {
            resetAll();
            confirmed(1, 11, d);
            join(2, 1, d);
            cancelAs(11, reservationId(11, 1, d));
            long held = heldId(2, 1, d);
            addressFor(2);
            // - 수락 시간은 1초 뒤에 끝남. 라운드마다 수락 시도를 조금씩 늦춰 만료 전후에 걸리게 함
            db.update("UPDATE Reservation SET hold_expires_at = NOW() + INTERVAL 1 SECOND WHERE id = ?", held);
            long sweepUntil = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1500);
            long acceptAt = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(800 + round * 100L);

            List<Callable<Boolean>> tasks = new ArrayList<>();
            // - 수락: 만료 전후에 20ms 간격으로 시도. 성공하거나 거절되면 끝
            tasks.add(() -> {
                asUser(2);
                try {
                    while (System.nanoTime() < acceptAt) Thread.sleep(5);
                    while (System.nanoTime() < sweepUntil) {
                        try { waitlistService.accept(held); return true; }
                        catch (RentalRejectedException e) { return false; }
                    }
                    return false;
                } finally { SecurityContextHolder.clearContext(); }
            });
            // - 매분 작업 대신 10ms 간격으로 계속 돌림
            tasks.add(() -> {
                while (System.nanoTime() < sweepUntil) {
                    waitlistService.sweep();
                    Thread.sleep(10);
                }
                return true;
            });
            together(tasks);

            // - 두 표가 같은 결과를 가져야 함. 수락이 이기면 CONFIRMED/ACCEPTED, 시간이 이기면 EXPIRED/EXPIRED
            String reservation = text("SELECT status FROM Reservation WHERE id=?", held);
            String wait = waitStatus(waitId(2, 1, d));
            assertThat(reservation + "/" + wait).as("round %s", round).isIn("CONFIRMED/ACCEPTED", "EXPIRED/EXPIRED");
        }
    }

    @Test void declineCancelsTheHoldAndOffersTheNextWaiter() {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);

        asUser(2);
        waitlistService.decline(held);
        SecurityContextHolder.clearContext();

        assertThat(text("SELECT status FROM Reservation WHERE id=?", held)).isEqualTo("CANCELLED");
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE id=?", held)).isEqualTo("DECLINED");
        assertThat(waitStatus(waitId(2, 1, d))).isEqualTo("CANCELLED");
        assertThat(waitStatus(waitId(3, 1, d))).isEqualTo("OFFERED");
    }

    @Test void cancellingAWaitingEntryOnlyWorksForItsOwner() {
        LocalDate d = sceneBookingWithTwoWaiters();
        long wait = waitId(2, 1, d);
        asUser(3);
        try {
            assertThatThrownBy(() -> waitlistService.cancelWaiting(wait)).isInstanceOfSatisfying(ResponseStatusException.class,
                    e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
        } finally {
            SecurityContextHolder.clearContext();
        }
        asUser(2);
        try {
            waitlistService.cancelWaiting(wait);
        } finally {
            SecurityContextHolder.clearContext();
        }
        assertThat(waitStatus(wait)).isEqualTo("CANCELLED");
    }

    // ---- 상태에 따른 효과

    @Test void heldEntriesAreNotStartedNotInBrandListNotInQuotaAndBlockOthers() {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);

        // - 시작 작업은 확정 예약만 시작
        db.update("UPDATE Reservation SET start_date = CURDATE() WHERE id = ?", held);
        rentalService.startDueReservations();
        assertThat(text("SELECT status FROM Reservation WHERE id=?", held)).isEqualTo("HELD");
        db.update("UPDATE Reservation SET start_date = ? WHERE id = ?", d, held);

        assertThat(reservationService.findUpcomingOfBrand(1L)).noneMatch(r -> r.getId() == held);
        assertThat(reservationService.usedCount(2L, d)).isZero();
        assertThatThrownBy(() -> reserve(4, 1, d)).isInstanceOf(RentalRejectedException.class)
                .hasMessage("이 기간에는 이미 예약이 있습니다.");
    }

    @Test void deletingTheItemCancelsWaitersAndHoldsWithNotices() {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);
        long waiterThree = waitId(3, 1, d);

        itemService.markAsNotExist(1L);

        assertThat(waitStatus(waiterThree)).isEqualTo("CANCELLED");
        assertThat(notifications(3, "WAITCLOSED:" + waiterThree)).isEqualTo(1);
        assertThat(text("SELECT status FROM Reservation WHERE id=?", held)).isEqualTo("CANCELLED");
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE id=?", held)).isEqualTo("ITEM_DELETED");
        assertThat(waitStatus(waitId(2, 1, d))).isEqualTo("CANCELLED");
        assertThat(text("SELECT message FROM Notification WHERE dedupe_key=?", "WAITCLOSED:" + waiterThree))
                .contains("상품이 삭제됨");
    }

    @Test void suspensionCancelsHoldsKeepsWaitingEntriesSkippedAndOffersAgainAfterReactivation() {
        LocalDate today = KoreaTime.today();
        LocalDate d = today.plusDays(3);
        LocalDate later = today.plusDays(20);
        confirmed(1, 11, d);
        confirmed(1, 10, later);
        join(2, 1, d);
        join(2, 1, later);
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);
        long waitLater = waitId(2, 1, later);

        // - 정지는 UserService.inactivateUser와 같은 순서: 상태를 INACTIVE로 바꾸고 남은 예약을 취소
        db.update("UPDATE User SET status_account = 'INACTIVE' WHERE id = 2");
        reservationService.cancelAllOfUser(2L);
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE id=?", held)).isEqualTo("ACCOUNT_CLOSED");
        assertThat(waitStatus(waitLater)).isEqualTo("WAITING");

        // - 정지 중에는 같은 날짜가 비어도 차례가 나가지 않음
        cancelAs(10, reservationId(10, 1, later));
        assertThat(waitStatus(waitLater)).isEqualTo("WAITING");
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE user_id = 2 AND status = 'HELD'")).isZero();

        // - 정지가 풀리면 매분 작업이 남은 대기에게 차례를 줌
        db.update("UPDATE User SET status_account = 'ACTIVE' WHERE id = 2");
        waitlistService.sweep();
        assertThat(waitStatus(waitLater)).isEqualTo("OFFERED");
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE user_id = 2 AND status = 'HELD' AND start_date = ?", later))
                .isEqualTo(1);
    }

    // - 배정 뒤에 정지된 회원의 차례는 매분 작업이 거두고, 다음 대기에게 넘김
    @Test void heldSlotOfAnInactiveMemberIsCancelledBySweepAndTheNextWaiterIsOffered() {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);
        long waiterThree = waitId(3, 1, d);

        // - 상태만 바꾸고 정지 취소 작업은 돌리지 않음 (배정 때 회원 행을 잠그지 않으므로 매분 작업이 정리)
        db.update("UPDATE User SET status_account = 'INACTIVE' WHERE id = 2");
        waitlistService.sweep();

        assertThat(text("SELECT status FROM Reservation WHERE id=?", held)).isEqualTo("CANCELLED");
        assertThat(text("SELECT cancel_reason FROM Reservation WHERE id=?", held)).isEqualTo("ACCOUNT_CLOSED");
        assertThat(waitStatus(waitId(2, 1, d))).isEqualTo("CANCELLED");
        assertThat(waitStatus(waiterThree)).isEqualTo("OFFERED");
        assertThat(num("SELECT COUNT(*) FROM Reservation WHERE user_id = 3 AND item_id = 1 AND status = 'HELD'")).isEqualTo(1);
    }

    @Test void brandClosingCancelsWaitersWithTheBrandNotice() {
        LocalDate d = sceneBookingWithTwoWaiters();
        long waiterTwo = waitId(2, 1, d);
        brandService.myDelete(1L);
        assertThat(waitStatus(waiterTwo)).isEqualTo("CANCELLED");
        assertThat(text("SELECT message FROM Notification WHERE dedupe_key=?", "WAITCLOSED:" + waiterTwo))
                .contains("브랜드 운영 종료");
    }

    @Test void withdrawalClosesWaitingSilently() {
        LocalDate d = sceneBookingWithTwoWaiters();
        long waiterThree = waitId(3, 1, d);
        userService.markAsDeleted(3L);
        assertThat(waitStatus(waiterThree)).isEqualTo("CANCELLED");
        assertThat(notifications(3, "WAITCLOSED:" + waiterThree)).isZero();
    }

    // ---- 비어 난 대기 날짜, 동시 정리, 탈퇴 알림

    // - 예약이 취소돼 날짜가 비었지만 아직 차례가 나가지 않은 대기는 보통 날짜로 보이고, 예약하면 대기가 닫힘
    @Test void aFreeWaitingDateIsBookableInTheCalendarAndBookingItClosesTheWait() {
        LocalDate d = KoreaTime.today().plusDays(3);
        confirmed(1, 11, d);
        join(2, 1, d);
        db.update("UPDATE Reservation SET status = 'CANCELLED' WHERE user_id = 11 AND item_id = 1");

        ReservationService.Calendar calendar = reservationService.calendar(1L, 2L);
        assertThat(calendar.waiting()).doesNotContain(d);
        assertThat(calendar.unavailable()).doesNotContain(d);
        assertThat(calendar.waitable()).doesNotContain(d);
        assertThat(calendar.quotaFull()).doesNotContain(d);

        reserve(2, 1, d);
        assertThat(waitStatus(waitId(2, 1, d))).isEqualTo("CANCELLED");
    }

    // - 상품 삭제와 회원 탈퇴가 다른 상품에서 동시에 일어나도 예외 없이 상태가 맞음
    @Test void itemDeletionAndWithdrawalOnDifferentItemsRunTogetherConsistently() throws Exception {
        LocalDate d = KoreaTime.today().plusDays(3);
        for (int round = 0; round < 4; round++) {
            resetAll();
            confirmed(1, 9, d);
            confirmed(2, 10, d);
            join(2, 1, d);
            join(3, 2, d);

            List<Callable<Boolean>> tasks = new ArrayList<>();
            tasks.add(() -> { itemService.markAsNotExist(1L); return true; });
            tasks.add(() -> { reservationService.cancelAllOfUser(10L); return true; });
            tasks.add(() -> { waitlistService.sweep(); return true; });
            assertThat(together(tasks)).as("round %s", round).isEqualTo(3);

            assertThat(text("SELECT status FROM Reservation WHERE user_id = 9")).as("round %s", round).isEqualTo("CANCELLED");
            assertThat(text("SELECT cancel_reason FROM Reservation WHERE user_id = 9")).isEqualTo("ITEM_DELETED");
            assertThat(waitStatus(waitId(2, 1, d))).as("round %s", round).isEqualTo("CANCELLED");
            assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id = 1 AND status = 'HELD'")).isZero();
            assertThat(text("SELECT status FROM Reservation WHERE user_id = 10")).isEqualTo("CANCELLED");
            assertThat(waitStatus(waitId(3, 2, d))).as("round %s", round).isEqualTo("OFFERED");
            assertThat(num("SELECT COUNT(*) FROM Reservation WHERE item_id = 2 AND status = 'HELD'")).isEqualTo(1);
        }
    }

    // - 차례(HELD)가 있는 회원의 탈퇴는 브랜드에 알리지 않고, 확정 예약은 알림
    @Test void withdrawingWithAHoldSendsNoBrandNoticeButAConfirmedBookingDoes() {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);
        userService.markAsDeleted(2L);
        assertThat(num("SELECT COUNT(*) FROM Notification WHERE brand_id = 1 AND dedupe_key = ?", "CANCEL:" + held)).isZero();

        LocalDate later = KoreaTime.today().plusDays(10);
        confirmed(1, 4, later);
        long booked = reservationId(4, 1, later);
        userService.markAsDeleted(4L);
        assertThat(num("SELECT COUNT(*) FROM Notification WHERE brand_id = 1 AND dedupe_key = ?", "CANCEL:" + booked)).isEqualTo(1);
    }

    // - 상품·회원 동시 작업에서 쓰는 초기화: 예약·대기·알림을 비우고 상품 1~2를 대여 가능으로
    private void resetAll() {
        db.update("DELETE FROM Waitlist");
        db.update("DELETE FROM Reservation");
        db.update("DELETE FROM Rental");
        db.update("DELETE FROM Notification");
        db.update("UPDATE Item SET is_available = true, is_paused = false, is_exist = true WHERE id IN (1, 2)");
        db.update("UPDATE User SET status_account = 'ACTIVE' WHERE id > 1");
    }

    // ---- 달력

    @Test void waitableDaysMatchJoinForEveryUnavailableDay() {
        LocalDate today = KoreaTime.today();
        confirmed(1, 11, today.plusDays(3));
        confirmed(1, 10, today.plusDays(15));
        ReservationService.Calendar calendar = reservationService.calendar(1L, 2L);
        ReservationService.Calendar anonymous = reservationService.calendar(1L, null);
        assertThat(anonymous.waitable()).isEqualTo(calendar.waitable());
        assertThat(calendar.waitable()).isNotEmpty();

        for (LocalDate d = today.plusDays(1); !d.isAfter(calendar.lastDay()); d = d.plusDays(1)) {
            boolean waitable = calendar.waitable().contains(d);
            if (!calendar.unavailable().contains(d)) {
                assertThat(waitable).as("free day %s", d).isFalse();
                continue;
            }
            boolean joined;
            try {
                join(2, 1, d);
                joined = true;
            } catch (RentalRejectedException e) {
                joined = false;
            }
            assertThat(joined).as("day %s", d).isEqualTo(waitable);
            if (joined) {
                // - 다음 날짜 확인을 위해 방금 건 대기를 취소
                db.update("UPDATE Waitlist SET status = 'CANCELLED' WHERE user_id = 2 AND status = 'WAITING'");
            }
        }
    }

    @Test void myWaitingDaysAreShownAsWaitingNotWaitable() {
        LocalDate today = KoreaTime.today();
        confirmed(1, 11, today.plusDays(3));
        join(2, 1, today.plusDays(3));
        ReservationService.Calendar calendar = reservationService.calendar(1L, 2L);
        assertThat(calendar.waiting()).containsExactly(today.plusDays(3));
        assertThat(calendar.waitable()).doesNotContain(today.plusDays(3));
        assertThat(calendar.unavailable()).contains(today.plusDays(3));
        // - 다른 회원에게는 같은 날이 대기 가능
        assertThat(reservationService.calendar(1L, 3L).waitable()).contains(today.plusDays(3));
    }

    @Test void closedItemsAndSuspendedMembersGetNoWaitableDays() {
        LocalDate today = KoreaTime.today();
        confirmed(1, 11, today.plusDays(3));
        db.update("UPDATE Item SET is_paused = true WHERE id = 1");
        assertThat(reservationService.calendar(1L, 2L).waitable()).isEmpty();
        db.update("UPDATE Item SET is_paused = false WHERE id = 1");
        db.update("UPDATE User SET status_account = 'INACTIVE' WHERE id = 2");
        assertThat(reservationService.calendar(1L, 2L).waitable()).isEmpty();
    }

    // ---- 화면과 요청 흐름

    @Test void reservationsPageShowsOfferAndWaitingSectionsWithCsrfForms() throws Exception {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);

        String offer = mvc.perform(get("/user/reservations").session(login("user2")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("대기 차례가 왔습니다")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/user/reservations/" + held + "/accept")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"_csrf\"")))
                .andReturn().getResponse().getContentAsString();
        assertThat(offer).contains("수락").contains("거절").contains("까지");
        // - 차례가 온 건은 예약 내역 표에 다시 나오지 않음
        assertThat(offer.split("대기 차례가 왔습니다", -1)[1]).doesNotContain("예약 확정");

        mvc.perform(get("/user/reservations").session(login("user3")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("대기 중")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("같은 날짜 앞 대기 0명")));
    }

    @Test void heldRowAppearsOnlyInTheOfferSectionNotInTheMainTable() throws Exception {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        String html = mvc.perform(get("/user/reservations").session(login("user2")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(html.split("셔츠1", -1).length - 1).isEqualTo(1);
    }

    @Test void itemPageOffersTheWaitFormToMembersAndAnonymousVisitors() throws Exception {
        mvc.perform(get("/item/detail/1").session(login("user2")))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"waitForm\"")));
        mvc.perform(get("/item/detail/1"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"waitForm\"")));
    }

    @Test void joinPostRedirectsWithAMessageOrARejection() throws Exception {
        LocalDate d = KoreaTime.today().plusDays(3);
        mvc.perform(post("/user/waitlist").with(csrf()).session(login("user2"))
                        .param("itemId", "1").param("startDate", d.toString()))
                .andExpect(redirectedUrl("/item/detail/1"))
                .andExpect(flash().attribute("rentalError", "지금 예약할 수 있는 날짜입니다. 바로 예약해 주세요."));

        confirmed(1, 11, d);
        mvc.perform(post("/user/waitlist").with(csrf()).session(login("user2"))
                        .param("itemId", "1").param("startDate", d.toString()))
                .andExpect(redirectedUrl("/item/detail/1"))
                .andExpect(flash().attribute("msg", "대기를 신청했습니다. 차례가 오면 알려 드립니다."));
        assertThat(num("SELECT COUNT(*) FROM Waitlist WHERE user_id=2 AND status='WAITING'")).isEqualTo(1);
    }

    @Test void acceptPostRedirectsBackToTheReservations() throws Exception {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);
        addressFor(2);
        mvc.perform(post("/user/reservations/" + held + "/accept").with(csrf()).session(login("user2")))
                .andExpect(redirectedUrl("/user/reservations"))
                .andExpect(flash().attribute("msg", "예약을 확정했습니다. 배송을 준비해 드립니다."));
        assertThat(text("SELECT status FROM Reservation WHERE id=?", held)).isEqualTo("CONFIRMED");
    }

    @Test void declinePostRedirectsAndOffersTheNextWaiter() throws Exception {
        LocalDate d = sceneBookingWithTwoWaiters();
        cancelAs(11, reservationId(11, 1, d));
        long held = heldId(2, 1, d);
        mvc.perform(post("/user/reservations/" + held + "/decline").with(csrf()).session(login("user2")))
                .andExpect(redirectedUrl("/user/reservations"))
                .andExpect(flash().attribute("msg", "차례를 거절했습니다."));
        assertThat(waitStatus(waitId(3, 1, d))).isEqualTo("OFFERED");
    }

    @Test void anonymousPostGoesToLoginAndBrandPostIsForbidden() throws Exception {
        LocalDate d = KoreaTime.today().plusDays(3);
        mvc.perform(post("/user/waitlist").with(csrf()).param("itemId", "1").param("startDate", d.toString()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));
        mvc.perform(post("/user/waitlist").with(csrf()).session(login("brand1"))
                        .param("itemId", "1").param("startDate", d.toString()))
                .andExpect(status().isForbidden());
        assertThat(num("SELECT COUNT(*) FROM Waitlist")).isZero();
    }

    // ---- 마이그레이션

    @Test void phase8MigrationRunsTwiceOnTheDdlDatabase() {
        new ResourceDatabasePopulator(new FileSystemResource("ERD/migration/phase8_waitlist.sql")).execute(dataSource);
        new ResourceDatabasePopulator(new FileSystemResource("ERD/migration/phase8_waitlist.sql")).execute(dataSource);
        assertThat(num("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'Waitlist'"))
                .isEqualTo(1);
    }

    @Test void phase8MigrationCreatesTheTableOnADatabaseWithoutIt() {
        db.update("DROP TABLE Waitlist");
        new ResourceDatabasePopulator(new FileSystemResource("ERD/migration/phase8_waitlist.sql")).execute(dataSource);
        new ResourceDatabasePopulator(new FileSystemResource("ERD/migration/phase8_waitlist.sql")).execute(dataSource);
        assertThat(num("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'Waitlist'"))
                .isEqualTo(1);
        assertThat(num("SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'Waitlist' AND INDEX_NAME = 'UK_Waitlist_reservation'"))
                .isPositive();
    }
}
