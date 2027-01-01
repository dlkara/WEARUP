package com.lec.spring.service;

import com.lec.spring.domain.Item;
import com.lec.spring.domain.Reservation;
import com.lec.spring.domain.User;
import com.lec.spring.domain.Waitlist;
import com.lec.spring.repository.ItemRepository;
import com.lec.spring.repository.ReservationRepository;
import com.lec.spring.repository.UserRepository;
import com.lec.spring.repository.WaitlistRepository;
import com.lec.spring.security.MutationLog;
import com.lec.spring.util.KoreaTime;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * - 대기 순서대로 차례(HELD 예약)를 주는 배정 규칙
 * - 호출하는 쪽이 이미 상품 잠금을 잡은 트랜잭션 안에서만 부름
 * - 회원의 대여 횟수는 보지 않음. 수락할 때 판정
 */
@Component
public class WaitlistAllocator {

    private static final DateTimeFormatter MONTH_DAY_TIME = DateTimeFormatter.ofPattern("M월 d일 HH:mm");

    private final WaitlistRepository waitlistRepository;
    private final ReservationRepository reservationRepository;
    private final ItemRepository itemRepository;
    private final UserRepository userRepository;
    private final NotificationService notificationService;

    public WaitlistAllocator(WaitlistRepository waitlistRepository, ReservationRepository reservationRepository,
                             ItemRepository itemRepository, UserRepository userRepository,
                             NotificationService notificationService) {
        this.waitlistRepository = waitlistRepository;
        this.reservationRepository = reservationRepository;
        this.itemRepository = itemRepository;
        this.userRepository = userRepository;
        this.notificationService = notificationService;
    }

    // - 비어 있는 날짜를 대기 순서대로 차례로 줌. 한 건을 주면 그 날짜가 막히므로 다음 건은 다시 확인
    public void offerNext(Long itemId) {
        Item item = itemRepository.findById(itemId);
        if (item == null || !Boolean.TRUE.equals(item.getIsExist()) || Boolean.TRUE.equals(item.getIsPaused())) return;

        LocalDateTime now = KoreaTime.now();
        LocalDate today = now.toLocalDate();
        for (Waitlist waiting : waitlistRepository.findWaitingOfItem(itemId)) {
            LocalDate start = waiting.getStartDate();
            LocalDateTime expiry = BookingRules.holdExpiry(now, start);
            // - 시작일이 너무 가까우면 차례를 주지 않음. 대기는 그대로 둠 (만료 작업이 정리)
            if (expiry == null) continue;
            // - 회원 상태는 읽기만 함 (다른 회원 행은 잠그지 않음)
            if (!memberCanHold(waiting.getUserId(), start)) continue;
            // - 앞 건이 준 차례로 막혔는지 매번 다시 확인
            if (reservationRepository.findBlocking(itemId, start, BookingRules.occupiedUntil(start), today) != null) continue;
            // - 대기 상태가 아직 WAITING일 때만 차례를 줌 (0행이면 다른 작업이 먼저 처리)
            if (waitlistRepository.markOffered(waiting.getId()) == 0) continue;

            Reservation hold = Reservation.startingOn(start);
            hold.setUserId(waiting.getUserId());
            hold.setItemId(itemId);
            hold.setStatus("HELD");
            hold.setHoldExpiresAt(expiry);
            hold.setCreatedAt(now);
            reservationRepository.save(hold);
            waitlistRepository.linkReservation(waiting.getId(), hold.getId());
            MutationLog.success("OFFER", "RESERVATION", hold.getId(), waiting.getUserId());

            notificationService.notifyUser(waiting.getUserId(),
                    item.getName() + " 대기 차례가 왔습니다. " + expiry.format(MONTH_DAY_TIME) + "까지 수락해 주세요.",
                    "/user/reservations", "OFFER:" + hold.getId());
        }
    }

    // - 차례가 온 대기(OFFERED)가 수락·거절·만료·취소로 끝날 때 대기 쪽 상태를 맞춤
    public void closeByReservation(Long reservationId, String status) {
        waitlistRepository.closeByReservation(reservationId, status);
    }

    // - 배정을 받을 수 있는 회원인지. 정지·탈퇴·구독 종료·구독 마지막 날 이후 시작일은 건너뜀
    private boolean memberCanHold(Long userId, LocalDate start) {
        User user = userRepository.findById(userId);
        if (user == null || !"ACTIVE".equals(user.getStatusAccount())) return false;
        if (user.getPlanId() == null || user.getPaidAt() == null || !userRepository.hasActivePlan(userId)) return false;
        return !start.isAfter(BookingRules.lastSubscriptionDay(user));
    }
}
