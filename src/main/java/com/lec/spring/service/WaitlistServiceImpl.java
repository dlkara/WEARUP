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
import java.util.List;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
@Slf4j
public class WaitlistServiceImpl implements WaitlistService {

    // - 차례가 왔는데 이미 처리됐거나 수락 시간이 지난 경우 (화면 문구 통일)
    private static final String EXPIRED_MESSAGE = "이미 처리됐거나 수락 시간이 지났습니다.";

    private final WaitlistRepository waitlistRepository;
    private final ReservationRepository reservationRepository;
    private final ItemRepository itemRepository;
    private final UserRepository userRepository;
    private final PlanRepository planRepository;
    private final ResourceAccess resourceAccess;
    private final NotificationService notificationService;
    private final ReservationService reservationService;
    private final WaitlistAllocator waitlistAllocator;
    private final PlatformTransactionManager transactionManager;

    @Override
    public void join(Long userId, Long itemId, LocalDate startDate) {
        LocalDate today = KoreaTime.today();
        if (startDate == null || !startDate.isAfter(today)) {
            throw new RentalRejectedException("오늘 이후 날짜만 대기할 수 있습니다.");
        }
        if (startDate.isAfter(today.plusDays(BookingRules.SUBSCRIPTION_LAST_OFFSET))) {
            throw new RentalRejectedException("선택할 수 없는 날짜입니다.");
        }
        // - 시작일이 너무 가까우면 차례가 와도 수락 시간을 줄 수 없으므로 대기도 받지 않음
        if (BookingRules.holdExpiry(KoreaTime.now(), startDate) == null) {
            throw new RentalRejectedException("시작일이 너무 가까워 대기할 수 없습니다.");
        }

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        LockRetry.run(() -> tx.executeWithoutResult(status -> {
            // - 상품과 회원을 잠근 뒤에 읽어야 동시에 들어온 예약·대기를 봄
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
                throw new RentalRejectedException("계정 상태 때문에 대기할 수 없습니다.");
            }
            if (user.getPlanId() == null || user.getPaidAt() == null || !userRepository.hasActivePlan(userId)) {
                throw new RentalRejectedException("구독 중인 회원만 대기할 수 있습니다.");
            }
            LocalDate lastDay = BookingRules.lastSubscriptionDay(user);
            if (startDate.isAfter(lastDay)) {
                throw new RentalRejectedException("구독이 끝나는 " + BookingRules.monthDay(lastDay)
                        + "까지만 대기할 수 있습니다.");
            }

            // - 실제로 겹치는 예약만 본다 (정비 기간이 지난 옛 예약은 제외)
            List<Reservation> overlapping = overlapping(itemId, startDate, today);
            if (overlapping.isEmpty()) {
                throw new RentalRejectedException("지금 예약할 수 있는 날짜입니다. 바로 예약해 주세요.");
            }
            if (overlapping.stream().anyMatch(r -> userId.equals(r.getUserId()))) {
                throw new RentalRejectedException("이미 내 예약이나 대여가 있는 기간입니다.");
            }
            if (waitlistRepository.countOpenOfUserOnDate(userId, itemId, startDate) > 0) {
                throw new RentalRejectedException("이미 대기 중인 날짜입니다.");
            }
            if (waitlistRepository.countOpenOfUser(userId, today) >= BookingRules.WAIT_LIMIT) {
                throw new RentalRejectedException("대기는 " + BookingRules.WAIT_LIMIT + "건까지 신청할 수 있습니다.");
            }

            Waitlist waiting = Waitlist.builder()
                    .userId(userId)
                    .itemId(itemId)
                    .startDate(startDate)
                    .status("WAITING")
                    .createdAt(KoreaTime.now())
                    .build();
            waitlistRepository.save(waiting);
            MutationLog.success("WAIT", "WAITLIST", waiting.getId(), userId);
        }));
    }

    @Override
    public void cancelWaiting(Long waitlistId) {
        Long actorId = resourceAccess.requireUserId();
        Waitlist probe = waitlistRepository.findById(waitlistId);
        if (probe == null) throw missing("WAITLIST", waitlistId, actorId);
        if (!actorId.equals(probe.getUserId())) throw denied("WAITLIST", waitlistId, actorId);

        LockRetry.run(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            itemRepository.lockById(probe.getItemId());
            // - 차례가 막 왔으면 WAITING이 아니므로 0행
            if (waitlistRepository.changeWaiting(waitlistId, "CANCELLED") == 0) {
                throw new RentalRejectedException("이미 차례가 왔거나 끝난 대기입니다.");
            }
            MutationLog.success("CANCEL", "WAITLIST", waitlistId, actorId);
        }));
    }

    @Override
    public void accept(Long reservationId) {
        Long actorId = resourceAccess.requireUserId();
        Reservation probe = reservationRepository.findById(reservationId);
        if (probe == null) throw missing("RESERVATION", reservationId, actorId);
        if (!actorId.equals(probe.getUserId())) throw denied("RESERVATION", reservationId, actorId);

        LockRetry.run(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            // - 상품을 먼저, 그 다음 회원 (대여 횟수 판정은 회원 행을 잠근 뒤에)
            itemRepository.lockById(probe.getItemId());
            userRepository.lockById(actorId);

            LocalDateTime now = KoreaTime.now();
            Reservation current = reservationRepository.findById(reservationId);
            if (current == null || !"HELD".equals(current.getStatus())
                    || current.getHoldExpiresAt() == null || !now.isBefore(current.getHoldExpiresAt())) {
                throw new RentalRejectedException(EXPIRED_MESSAGE);
            }

            Item item = itemRepository.findById(current.getItemId());
            if (item == null || !Boolean.TRUE.equals(item.getIsExist())) {
                throw new RentalRejectedException("존재하지 않거나 삭제된 상품입니다.");
            }
            // - 수락 뒤에 중지된 상품도 수락은 막지 않음 (차례는 이미 준 것)
            User user = userRepository.findById(actorId);
            if (user == null || !"ACTIVE".equals(user.getStatusAccount())) {
                throw new RentalRejectedException("계정 상태 때문에 수락할 수 없습니다.");
            }
            if (user.getPlanId() == null || user.getPaidAt() == null || !userRepository.hasActivePlan(actorId)) {
                throw new RentalRejectedException("구독 중인 회원만 수락할 수 있습니다.");
            }
            LocalDate lastDay = BookingRules.lastSubscriptionDay(user);
            if (current.getStartDate().isAfter(lastDay)) {
                throw new RentalRejectedException("구독이 끝나는 " + BookingRules.monthDay(lastDay)
                        + "까지만 수락할 수 있습니다.");
            }
            // - 배송지가 없으면 확정 뒤 배송할 수 없으므로 수락을 막음
            if (isBlank(user.getPhoneNum()) || isBlank(user.getAddress()) || isBlank(user.getAddressDetail())) {
                throw new RentalRejectedException("배송지와 연락처를 먼저 등록해 주세요.");
            }
            Plan plan = planRepository.findByPlanId(user.getPlanId());
            int limit = plan == null || plan.getCount() == null ? 0 : plan.getCount();
            // - 거절하면 HELD가 그대로 남음. 다른 예약을 취소하면 같은 시간 안에 다시 수락 가능
            if (reservationService.usedCount(actorId, current.getStartDate()) >= limit) {
                throw new RentalRejectedException("이 주의 대여 횟수를 모두 사용했습니다. 다른 예약을 취소하면 시간 안에 다시 수락할 수 있습니다.");
            }

            if (reservationRepository.confirmHeld(reservationId, now) == 0) {
                throw new RentalRejectedException(EXPIRED_MESSAGE);
            }
            waitlistAllocator.closeByReservation(reservationId, "ACCEPTED");
            MutationLog.success("ACCEPT", "RESERVATION", reservationId, actorId);

            notificationService.notifyBrand(item.getBrand().getId(),
                    item.getName() + " " + BookingRules.monthDay(current.getStartDate()) + " 예약이 들어왔습니다.",
                    "/brand/reservation/list", "RESERVE:" + reservationId);
        }));
    }

    @Override
    public void decline(Long reservationId) {
        Long actorId = resourceAccess.requireUserId();
        Reservation probe = reservationRepository.findById(reservationId);
        if (probe == null) throw missing("RESERVATION", reservationId, actorId);
        if (!actorId.equals(probe.getUserId())) throw denied("RESERVATION", reservationId, actorId);

        LockRetry.run(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            itemRepository.lockById(probe.getItemId());
            if (reservationRepository.changeStatus(reservationId, "HELD", "CANCELLED", "DECLINED") == 0) {
                throw new RentalRejectedException(EXPIRED_MESSAGE);
            }
            MutationLog.success("DECLINE", "RESERVATION", reservationId, actorId);
            waitlistAllocator.closeByReservation(reservationId, "CANCELLED");
            // - 거절한 날짜는 비었으니 다음 대기에게
            waitlistAllocator.offerNext(probe.getItemId());
        }));
    }

    // - 매분 실행. 각 단계가 한 건 실패해도 나머지는 계속 처리
    @Override
    public void sweep() {
        // (0) 정지·탈퇴 회원이 쥐고 있는 차례는 거둠. 배정 시점에 회원 행을 잠그지 않으므로 여기서 정리
        for (Long userId : idsOrEmpty("HOLD_SUSPENDED_QUERY_FAILED",
                reservationRepository::findHeldUserIdsNotActive)) {
            try {
                reservationService.cancelAllOfUser(userId);
            } catch (RuntimeException e) {
                log.error("event=HOLD_SUSPENDED_CANCEL_FAILED userId={} reasonCode=CANCEL_TRANSACTION_FAILED",
                        userId, e);
            }
        }

        // (a) 수락 시간이 지난 차례를 만료하고 다음 대기에게 넘김
        for (Long heldId : idsOrEmpty("HOLD_EXPIRE_QUERY_FAILED",
                () -> reservationRepository.findExpiredHeldIds(KoreaTime.now()))) {
            try {
                Reservation probe = reservationRepository.findById(heldId);
                if (probe == null) continue;
                LockRetry.run(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    itemRepository.lockById(probe.getItemId());
                    // - 잠근 뒤 다시 읽어 아직 HELD이고 시간이 지났을 때만 (수락과 동시에 와도 한쪽만 이김)
                    LocalDateTime now = KoreaTime.now();
                    Reservation current = reservationRepository.findById(heldId);
                    if (current == null || !"HELD".equals(current.getStatus())
                            || current.getHoldExpiresAt() == null || now.isBefore(current.getHoldExpiresAt())) {
                        return;
                    }
                    if (reservationRepository.changeStatus(heldId, "HELD", "EXPIRED", null) == 0) return;
                    waitlistAllocator.closeByReservation(heldId, "EXPIRED");
                    Item item = itemRepository.findById(probe.getItemId());
                    notificationService.notifyUser(probe.getUserId(),
                            (item == null ? "예약한 상품" : item.getName()) + " 대기 차례의 수락 시간이 지났습니다.",
                            "/user/reservations", "HOLDEXPIRED:" + heldId);
                    waitlistAllocator.offerNext(probe.getItemId());
                }));
            } catch (RuntimeException e) {
                log.error("event=HOLD_EXPIRE_FAILED reservationId={} reasonCode=EXPIRE_TRANSACTION_FAILED", heldId, e);
            }
        }

        // (b) 시작일이 지난 대기는 더 배정할 수 없으므로 한 번에 만료. 배정 조건과 겹치지 않아 잠금 없이 한 문장
        try {
            waitlistRepository.expireStale(KoreaTime.today());
        } catch (RuntimeException e) {
            log.error("event=WAIT_EXPIRE_STALE_FAILED reasonCode=UPDATE_FAILED", e);
        }

        // (c) 비어 있는데 남은 대기가 있으면 배정 (앞선 트리거가 빠졌을 때 보충)
        for (Long itemId : idsOrEmpty("WAIT_SWEEP_QUERY_FAILED", waitlistRepository::findItemIdsWithWaiting)) {
            try {
                LockRetry.run(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                    itemRepository.lockById(itemId);
                    waitlistAllocator.offerNext(itemId);
                }));
            } catch (RuntimeException e) {
                log.error("event=WAIT_SWEEP_FAILED itemId={} reasonCode=OFFER_TRANSACTION_FAILED", itemId, e);
            }
        }
    }

    // - 목록 조회가 실패해도 다음 단계는 계속 돌도록 빈 목록으로 대체
    private static List<Long> idsOrEmpty(String event, Supplier<List<Long>> query) {
        try {
            return query.get();
        } catch (RuntimeException e) {
            log.error("event={} reasonCode=QUERY_FAILED", event, e);
            return List.of();
        }
    }

    @Override
    public List<Waitlist> findMine(Long userId) {
        return waitlistRepository.findMine(userId, KoreaTime.today());
    }

    // - 이 기간과 겹치는 막힌 예약. 정비 기간 계산은 상태별 규칙(effectiveBlockedUntil)을 그대로 씀
    private List<Reservation> overlapping(Long itemId, LocalDate startDate, LocalDate today) {
        LocalDate end = BookingRules.occupiedUntil(startDate);
        return reservationRepository.findBlockingInRange(itemId, startDate, end, today).stream()
                .filter(b -> !b.getStartDate().isAfter(end) && !b.effectiveBlockedUntil(today).isBefore(startDate))
                .toList();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private ResponseStatusException missing(String resource, Long id, Long actorId) {
        log.info("event=RESOURCE_MISSING resource={} resourceId={} actorId={} reasonCode=RESOURCE_NOT_FOUND",
                resource, id, actorId);
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");
    }

    private ResponseStatusException denied(String resource, Long id, Long actorId) {
        log.warn("event=ACCESS_DENIED resource={} resourceId={} actorId={} reasonCode=RESOURCE_ACCESS_DENIED",
                resource, id, actorId);
        return new ResponseStatusException(HttpStatus.FORBIDDEN, "RESOURCE_ACCESS_DENIED");
    }
}
