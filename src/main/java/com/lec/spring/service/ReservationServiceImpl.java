package com.lec.spring.service;

import com.lec.spring.domain.Item;
import com.lec.spring.domain.Plan;
import com.lec.spring.domain.Reservation;
import com.lec.spring.domain.User;
import com.lec.spring.domain.Waitlist;
import com.lec.spring.repository.ItemRepository;
import com.lec.spring.repository.PlanRepository;
import com.lec.spring.repository.ReservationRepository;
import com.lec.spring.repository.UserRepository;
import com.lec.spring.repository.WaitlistRepository;
import com.lec.spring.security.MutationLog;
import com.lec.spring.security.ResourceAccess;
import com.lec.spring.util.KoreaTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class ReservationServiceImpl implements ReservationService {

    // - 취소 사유 코드. 화면에는 reasonText로 풀어서 보여줌
    static final String REASON_USER = "USER";
    static final String REASON_ITEM_DELETED = "ITEM_DELETED";
    static final String REASON_BRAND_CLOSED = "BRAND_CLOSED";
    static final String REASON_ACCOUNT_CLOSED = "ACCOUNT_CLOSED";
    static final String REASON_NOT_RETURNED = "NOT_RETURNED";
    static final String REASON_NOT_ELIGIBLE = "NOT_ELIGIBLE";
    static final String REASON_MISSED = "MISSED";
    static final String REASON_DECLINED = "DECLINED";

    private final ReservationRepository reservationRepository;
    private final WaitlistRepository waitlistRepository;
    private final UserRepository userRepository;
    private final ItemRepository itemRepository;
    private final PlanRepository planRepository;
    private final ResourceAccess resourceAccess;
    private final NotificationService notificationService;
    private final WaitlistAllocator waitlistAllocator;
    private final PlatformTransactionManager transactionManager;

    @Override
    public int usedCount(Long userId, LocalDate date) {
        User user = userRepository.findById(userId);
        if (user == null || user.getPaidAt() == null) return 0;

        // - 주 단위 경계는 결제일 기준. 스케줄러가 며칠 쉬어도 날짜로 바로 계산
        LocalDate paidDay = user.getPaidAt().toLocalDate();
        long days = ChronoUnit.DAYS.between(paidDay, date);
        LocalDate weekStart = paidDay.plusDays(7 * Math.floorDiv(days, 7));
        LocalDate weekEnd = weekStart.plusDays(6);
        return reservationRepository.countUsed(userId, user.getPaidAt(), weekStart, weekEnd);
    }

    @Override
    public void reserve(Long userId, Long itemId, LocalDate startDate, User delivery) {
        LocalDate today = KoreaTime.today();
        if (startDate == null || !startDate.isAfter(today)) {
            throw new RentalRejectedException("오늘 이후 날짜만 예약할 수 있습니다.");
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        LockRetry.run(() -> tx.executeWithoutResult(status -> {
            // - 잠금이 트랜잭션의 첫 문장. 잠근 뒤에 읽어야 동시에 들어온 예약·중지·삭제를 봄
            itemRepository.lockById(itemId);
            userRepository.lockById(userId);

            Item item = itemRepository.findById(itemId);
            if (item == null || !Boolean.TRUE.equals(item.getIsExist())) {
                throw new RentalRejectedException("존재하지 않거나 삭제된 상품입니다.");
            }
            if (Boolean.TRUE.equals(item.getIsPaused())) {
                throw new RentalRejectedException("대여를 중지한 상품입니다.");
            }

            User user = userRepository.findById(userId);
            if (user == null || !"ACTIVE".equals(user.getStatusAccount())) {
                throw new RentalRejectedException("계정 상태 때문에 예약할 수 없습니다.");
            }
            if (user.getPlanId() == null || !userRepository.hasActivePlan(userId) || user.getPaidAt() == null) {
                throw new RentalRejectedException("구독 중인 회원만 예약할 수 있습니다.");
            }
            LocalDate lastDay = BookingRules.lastSubscriptionDay(user);
            if (startDate.isAfter(lastDay)) {
                throw new RentalRejectedException("구독이 끝나는 " + BookingRules.monthDay(lastDay)
                        + "까지만 예약할 수 있습니다.");
            }

            // - 대여 7일과 정비 2일이 다른 예약과 겹치면 거절 (차례가 준 임시 예약도 포함)
            Reservation blocking = reservationRepository.findBlocking(itemId, startDate,
                    BookingRules.occupiedUntil(startDate), today);
            if (blocking != null) throw new RentalRejectedException(BookingRules.blockingMessage(blocking));

            // - 예약이 속한 주의 횟수. 다음 주 예약은 이번 주 횟수와 따로 셈
            Plan plan = planRepository.findByPlanId(user.getPlanId());
            int limit = plan == null || plan.getCount() == null ? 0 : plan.getCount();
            if (usedCount(userId, startDate) >= limit) {
                throw new RentalRejectedException(BookingRules.LIMIT_MESSAGE);
            }

            delivery.setId(userId);
            userRepository.updateUserAddress(delivery);
            userRepository.updateUserPhoneNum(delivery);

            LocalDateTime now = KoreaTime.now();
            Reservation reservation = Reservation.startingOn(startDate);
            reservation.setUserId(userId);
            reservation.setItemId(itemId);
            reservation.setStatus("CONFIRMED");
            reservation.setCreatedAt(now);
            reservationRepository.save(reservation);
            MutationLog.success("RESERVE", "RESERVATION", reservation.getId(), userId);
            // - 직접 예약했으니 같은 상품·날짜에 걸어 둔 내 대기는 더 필요 없음
            waitlistRepository.cancelWaitingOfUserOnDate(userId, itemId, startDate);

            notificationService.notifyBrand(item.getBrand().getId(),
                    item.getName() + " " + BookingRules.monthDay(startDate) + " 예약이 들어왔습니다.",
                    "/brand/reservation/list", "RESERVE:" + reservation.getId());
        }));
    }

    @Override
    public void cancel(Long reservationId) {
        // - 소유자 확인은 트랜잭션 밖에서 먼저 (상품 번호가 필요해서)
        Long actorId = resourceAccess.requireUserId();
        Reservation stored = reservationRepository.findById(reservationId);
        if (stored == null) throw missing(reservationId, actorId);
        if (!actorId.equals(stored.getUserId())) throw denied(reservationId, actorId);

        Long itemId = stored.getItemId();
        LocalDate today = KoreaTime.today();
        LockRetry.run(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            itemRepository.lockById(itemId);
            // - 시작일이 지났거나 이미 취소됐으면 0행. 시작 작업과 동시에 와도 한쪽만 이김
            if (reservationRepository.cancelUpcoming(reservationId, actorId, REASON_USER, today) == 0) {
                throw new RentalRejectedException("이미 시작됐거나 취소된 예약입니다.");
            }
            MutationLog.success("CANCEL", "RESERVATION", reservationId, actorId);
            Item item = itemRepository.findById(itemId);
            if (item != null) {
                notificationService.notifyBrand(item.getBrand().getId(),
                        item.getName() + " 예약이 회원에 의해 취소되었습니다.",
                        "/brand/reservation/list", "CANCEL:" + reservationId);
            }
            // - 날짜가 비었으니 다음 대기에 차례를 줌 (같은 트랜잭션)
            waitlistAllocator.offerNext(itemId);
        }));
    }

    @Override
    public void cancelAllOfUser(Long userId) {
        // - 원인이 회원이므로 브랜드에도 알림
        cancelOpenEach(reservationRepository.findOpenIdsByUser(userId), REASON_ACCOUNT_CLOSED, true);
    }

    @Override
    public void cancelAllOfItem(Long itemId) {
        // - 대기부터 닫아 두면 예약을 취소하는 동안 이 상품의 차례가 새로 나가지 않음
        closeWaitingEach(waitlistRepository.findWaitingOfItem(itemId), "상품이 삭제됨");
        cancelOpenEach(reservationRepository.findOpenIdsByItem(itemId), REASON_ITEM_DELETED, false);
    }

    @Override
    public void cancelAllOfBrand(Long brandId) {
        closeWaitingEach(waitlistRepository.findWaitingOfBrand(brandId), "브랜드 운영 종료");
        cancelOpenEach(reservationRepository.findOpenIdsByBrand(brandId), REASON_BRAND_CLOSED, false);
    }

    @Override
    public void closeWaitingOfUser(Long userId) {
        // - 탈퇴하는 회원의 대기는 조용히 닫음 (알림 없음)
        closeWaitingEach(waitlistRepository.findWaitingOfUser(userId), null);
    }

    @Override
    public void offerWaiting(Long itemId) {
        try {
            LockRetry.run(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                itemRepository.lockById(itemId);
                waitlistAllocator.offerNext(itemId);
            }));
        } catch (RuntimeException e) {
            // - 실패해도 화면 저장은 성공으로 둠. 매분 작업이 같은 배정을 다시 시도
            log.error("event=WAIT_OFFER_FAILED itemId={} reasonCode=OFFER_TRANSACTION_FAILED", itemId, e);
        }
    }

    // - 한 건이 실패해도 나머지는 계속 닫음. 실패한 번호는 로그에 남김
    // - notifyReason이 null이면 회원에게 알리지 않음 (탈퇴)
    private void closeWaitingEach(List<Waitlist> waits, String notifyReason) {
        for (Waitlist waiting : waits) {
            try {
                LockRetry.run(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    // - 상품을 먼저 잠그고 WAITING일 때만 닫음. 차례가 막 나갔으면 0행
                    itemRepository.lockById(waiting.getItemId());
                    if (waitlistRepository.changeWaiting(waiting.getId(), "CANCELLED") == 0) return;
                    if (notifyReason == null) return;
                    Item item = itemRepository.findById(waiting.getItemId());
                    notificationService.notifyUser(waiting.getUserId(),
                            (item == null ? "예약한 상품" : item.getName()) + " 대기가 종료되었습니다. (" + notifyReason + ")",
                            "/user/reservations", "WAITCLOSED:" + waiting.getId());
                }));
            } catch (RuntimeException e) {
                log.error("event=WAITLIST_CLOSE_FAILED waitlistId={} reasonCode=CLOSE_TRANSACTION_FAILED",
                        waiting.getId(), e);
            }
        }
    }

    // - 한 건이 실패해도 나머지는 계속 취소. 실패한 번호는 로그에 남김 (시작 작업과 같은 방식)
    private void cancelOpenEach(List<Long> reservationIds, String reason, boolean notifyBrand) {
        for (Long reservationId : reservationIds) {
            try {
                cancelOpenOne(reservationId, reason, notifyBrand);
            } catch (RuntimeException e) {
                log.error("event=RESERVATION_CANCEL_FAILED reservationId={} reasonCode=CANCEL_TRANSACTION_FAILED",
                        reservationId, e);
            }
        }
    }

    // - 한 건씩 상품을 잠그고 다시 읽어 아직 HELD/CONFIRMED일 때만 취소
    private void cancelOpenOne(Long reservationId, String reason, boolean notifyBrand) {
        Reservation probe = reservationRepository.findById(reservationId);
        if (probe == null) return;
        LockRetry.run(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            itemRepository.lockById(probe.getItemId());
            Reservation current = reservationRepository.findById(reservationId);
            if (current == null) return;
            if (!"HELD".equals(current.getStatus()) && !"CONFIRMED".equals(current.getStatus())) return;
            if (reservationRepository.cancelOpen(reservationId, reason) == 0) return;
            MutationLog.success("CANCEL", "RESERVATION", reservationId, current.getUserId());
            // - 차례가 왔던 대기(OFFERED)도 함께 끝냄. 확정 예약에는 대기가 없으므로 HELD일 때만 호출
            // - 확정 예약에 대해 대기 쪽 UPDATE를 보내면 맞는 행이 없어도 잠금을 잡아 다른 대기와 교착될 수 있음
            boolean wasHeld = "HELD".equals(current.getStatus());
            if (wasHeld) waitlistAllocator.closeByReservation(reservationId, "CANCELLED");

            Item item = itemRepository.findById(current.getItemId());
            notificationService.notifyUser(current.getUserId(),
                    (item == null ? "예약한 상품" : item.getName()) + " 예약이 취소되었습니다. (" + BookingRules.cancelReasonText(reason) + ")",
                    "/user/reservations", "CANCELLED:" + reservationId);
            // - 브랜드는 확정 예약만 본 상태이므로 차례(HELD)가 취소된 경우에는 알리지 않음
            if (notifyBrand && item != null && "CONFIRMED".equals(current.getStatus())) {
                notificationService.notifyBrand(item.getBrand().getId(),
                        item.getName() + " 예약이 회원 사정으로 취소되었습니다.",
                        "/brand/reservation/list", "CANCEL:" + reservationId);
            }
            waitlistAllocator.offerNext(probe.getItemId());
        }));
    }

    @Override
    public Calendar calendar(Long itemId, Long userId) {
        Item item = itemRepository.findFlags(itemId);
        if (item == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");

        LocalDate today = KoreaTime.today();
        // - 비회원과 구독이 없는 정상 회원은 오늘부터 27일 뒤까지 같은 달력을 봄 (구독 안내는 대여 버튼에서)
        LocalDate lastDay = today.plusDays(BookingRules.SUBSCRIPTION_LAST_OFFSET);
        User subscriber = null;
        boolean accountClosed = false;
        if (userId != null) {
            User member = userRepository.findById(userId);
            // - 정지·탈퇴 계정은 모든 날이 막힘
            accountClosed = member == null || !"ACTIVE".equals(member.getStatusAccount());
            if (!accountClosed && member.getPlanId() != null && member.getPaidAt() != null
                    && userRepository.hasActivePlan(userId)) {
                subscriber = member;
                lastDay = BookingRules.lastSubscriptionDay(member);
            }
        }

        List<LocalDate> unavailable = new ArrayList<>();
        List<LocalDate> quotaFull = new ArrayList<>();
        List<LocalDate> waitable = new ArrayList<>();
        List<LocalDate> waiting = new ArrayList<>();
        boolean closed = Boolean.TRUE.equals(item.getIsPaused()) || !Boolean.TRUE.equals(item.getIsExist());
        if (closed || accountClosed) {
            // - 중지·삭제 상품이나 정지 계정은 모든 날이 막힘 (대기도 받지 않음)
            for (LocalDate d = today; !d.isAfter(lastDay); d = d.plusDays(1)) unavailable.add(d);
            return new Calendar(today, lastDay, unavailable, quotaFull, waitable, waiting);
        }

        // - 오늘 대여는 지금 대여 중이거나 대여 가능 표시가 꺼졌으면 막힘
        boolean todayClosed = !Boolean.TRUE.equals(item.getIsAvailable()) || itemRepository.isRented(itemId);

        // - 내 미결 대기 날짜. 달력에서는 대기 중으로 따로 보이고, 다시 대기를 걸 수 없음
        Set<LocalDate> myWaiting = new HashSet<>();
        if (userId != null) myWaiting.addAll(waitlistRepository.findOpenDatesOfUserItem(userId, itemId, today));

        // - 한 번의 조회로 범위 안의 막힌 예약 전부 가져와 날짜마다 겹침을 계산
        List<Reservation> blocks = reservationRepository.findBlockingInRange(itemId, today,
                lastDay.plusDays(BookingRules.SPAN_DAYS), today);
        LocalDateTime now = KoreaTime.now();

        // - 구독 회원의 주간 횟수는 주마다 한 번만 조회
        Map<Long, Integer> weekUsed = new HashMap<>();
        Integer limit = null;
        if (subscriber != null) {
            Plan plan = planRepository.findByPlanId(subscriber.getPlanId());
            limit = plan == null || plan.getCount() == null ? 0 : plan.getCount();
        }

        for (LocalDate d = today; !d.isAfter(lastDay); d = d.plusDays(1)) {
            if (d.isEqual(today) && todayClosed) {
                unavailable.add(d);
                continue;
            }
            LocalDate end = BookingRules.occupiedUntil(d);
            boolean overlapped = false;
            boolean ownBooking = false;
            for (Reservation b : blocks) {
                if (!b.getStartDate().isAfter(end) && !b.effectiveBlockedUntil(today).isBefore(d)) {
                    overlapped = true;
                    if (b.getUserId() != null && b.getUserId().equals(userId)) ownBooking = true;
                }
            }
            if (overlapped) {
                unavailable.add(d);
                // - 내가 대기 중인 날이 실제로 막혀 있으면 대기 중으로 표시하고 다시 신청받지 않음
                if (myWaiting.contains(d)) {
                    waiting.add(d);
                    continue;
                }
                // - 다른 회원 예약 때문에 막힌 날만 대기를 받음. 내 예약과 겹치면 안 됨. 시작일이 너무 가까우면 안 됨
                if (!ownBooking && d.isAfter(today) && BookingRules.holdExpiry(now, d) != null) waitable.add(d);
                continue;
            }
            // - 대기 중이던 날이 비었으면 보통 날짜로 보임 (예약하면 그 대기는 닫힘). 아래 횟수 판정을 그대로 받음
            // - 상품은 비어 있어도 이번 주 횟수를 다 쓴 구독 회원에게는 막힘. 따로 표시
            if (subscriber != null) {
                long days = ChronoUnit.DAYS.between(subscriber.getPaidAt().toLocalDate(), d);
                long week = Math.floorDiv(days, 7);
                LocalDate day = d;
                int used = weekUsed.computeIfAbsent(week, w -> usedCount(userId, day));
                if (used >= limit) quotaFull.add(d);
            }
        }
        return new Calendar(today, lastDay, unavailable, quotaFull, waitable, waiting);
    }

    @Override
    public List<Reservation> findMine(Long userId) {
        return reservationRepository.findMine(userId);
    }

    @Override
    public List<Reservation> findUpcomingOfBrand(Long brandId) {
        return reservationRepository.findUpcomingOfBrand(brandId);
    }

    private ResponseStatusException missing(Long id, Long actorId) {
        log.info("event=RESOURCE_MISSING resource=RESERVATION resourceId={} actorId={} reasonCode=RESOURCE_NOT_FOUND",
                id, actorId);
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");
    }

    private ResponseStatusException denied(Long id, Long actorId) {
        log.warn("event=ACCESS_DENIED resource=RESERVATION resourceId={} actorId={} reasonCode=RESOURCE_ACCESS_DENIED",
                id, actorId);
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "RESOURCE_ACCESS_DENIED");
    }
}
