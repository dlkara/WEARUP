package com.lec.spring.service;

import com.lec.spring.domain.Item;
import com.lec.spring.domain.Plan;
import com.lec.spring.domain.Rental;
import com.lec.spring.domain.Reservation;
import com.lec.spring.domain.User;
import com.lec.spring.repository.ItemRepository;
import com.lec.spring.repository.PlanRepository;
import com.lec.spring.repository.RentalRepository;
import com.lec.spring.repository.ReservationRepository;
import com.lec.spring.repository.UserRepository;
import com.lec.spring.security.MutationLog;
import com.lec.spring.security.ResourceAccess;
import com.lec.spring.util.KoreaTime;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
public class RentalServiceImpl implements RentalService {

    private static final String LIMIT_MESSAGE = "대여할 수 없습니다. 구독 기간과 남은 대여 횟수를 확인해 주세요.";

    private final RentalRepository rentalRepository;
    private final ReservationRepository reservationRepository;
    private final ReservationService reservationService;
    private final ItemRepository itemRepository;
    private final ItemService itemService;
    private final UserRepository userRepository;
    private final PlanRepository planRepository;
    private final ResourceAccess resourceAccess;
    private final NotificationService notificationService;
    private final TransactionTemplate transactionTemplate;

    @Autowired
    public RentalServiceImpl(RentalRepository rentalRepository, ReservationRepository reservationRepository,
                             ReservationService reservationService, ItemRepository itemRepository,
                             ItemService itemService, UserRepository userRepository, PlanRepository planRepository,
                             ResourceAccess resourceAccess, NotificationService notificationService,
                             PlatformTransactionManager transactionManager) {
        this.rentalRepository = rentalRepository;
        this.reservationRepository = reservationRepository;
        this.reservationService = reservationService;
        this.itemRepository = itemRepository;
        this.itemService = itemService;
        this.userRepository = userRepository;
        this.planRepository = planRepository;
        this.resourceAccess = resourceAccess;
        this.notificationService = notificationService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public List<Rental> findAllByUserId(Long userId) {
        return rentalRepository.findAllByUserId(userId);
    }

    @Override
    public List<Rental> findRentalsByBrandId(Long brandId) {
        return rentalRepository.findAllByBrandId(brandId);
    }

    @Override
    public void updateReturned(Long rentalId) {
        // - 상품 번호가 필요해서 트랜잭션 밖에서 권한을 먼저 확인
        Rental rental = resourceAccess.requireRentalOwner(rentalId);
        Long itemId = rental.getItem().getId();
        transactionTemplate.executeWithoutResult(status -> {
            // - 상품을 먼저 잠가 같은 반납 요청이 동시에 와도 한 번만 처리
            itemRepository.lockById(itemId);
            // - 이미 반납된 건을 다시 보내 현재 대여 중인 상품이 대여 가능으로 바뀌지 않게 함
            if (rentalRepository.updateReturned(rentalId) == 0) return;
            // - 대여 기간이 끝났으니 정비 기간 2일을 더해 막음. 예약이 없는 옛 대여도 허용
            reservationRepository.finish(rentalId, KoreaTime.today().plusDays(Reservation.CLEANING_DAYS));
            itemService.reopen(itemId);
            MutationLog.success("RETURN", "RENTAL", rentalId, resourceAccess.requireBrandId());
        });
    }

    @Override
    public void updateOverdueStatus() {
        rentalRepository.updateOverdue();
    }


    @Override
    @Transactional
    public void rentItem(Long userId, Long itemId, User delivery) {
        // - 잠그기 전에 읽으면 REPEATABLE READ 스냅샷이 오래돼 방금 생긴 예약을 놓침
        // - 그래서 상품과 회원을 먼저 잠그고, 그 뒤에 읽는 문장부터 최신 상태를 봄
        itemRepository.lockById(itemId);
        userRepository.lockById(userId);

        LocalDate today = KoreaTime.today();

        // - 먼저 조회하고 판단하면 동시 요청이 함께 통과하므로 UPDATE 결과 행 수로 판정
        if (itemService.claim(itemId) == 0) {
            throw new RentalRejectedException("이미 대여 중이거나 더 이상 대여할 수 없는 상품입니다.");
        }

        // - 대여 기간 7일과 정비 2일을 더한 범위가 겹치는 예약이 있으면 거절
        Reservation blocking = reservationRepository.findBlocking(itemId, today,
                today.plusDays(Reservation.RENTAL_DAYS + Reservation.CLEANING_DAYS));
        if (blocking != null) {
            if ("DONE".equals(blocking.getStatus())) {
                LocalDate available = blocking.getBlockedUntil().plusDays(1);
                throw new RentalRejectedException("정비 중인 상품입니다. "
                        + available.format(DateTimeFormatter.ofPattern("M월 d일")) + "부터 대여할 수 있습니다.");
            }
            throw new RentalRejectedException("이 기간에는 이미 예약이 있습니다.");
        }

        // - 이번 주 횟수는 예약 기준으로 다시 셈. 결제 정보가 없으면 한도 0
        User user = userRepository.findById(userId);
        Plan plan = user == null || user.getPlanId() == null ? null : planRepository.findByPlanId(user.getPlanId());
        int limit = plan == null || plan.getCount() == null ? 0 : plan.getCount();
        int usedCount = reservationService.usedCount(userId, today);
        if (usedCount >= limit) {
            throw new RentalRejectedException(LIMIT_MESSAGE);
        }
        // - 자정 작업이 빠져 rental_cnt가 지난주 값이어도 화면과 같은 횟수로 판정
        userRepository.syncRentalCnt(userId, usedCount);
        if (userRepository.useRental(userId) == 0) {
            throw new RentalRejectedException(LIMIT_MESSAGE);
        }

        delivery.setId(userId);
        userRepository.updateUserAddress(delivery);
        userRepository.updateUserPhoneNum(delivery);

        LocalDateTime now = KoreaTime.now();
        Rental rental = Rental.builder()
                .user(User.builder().id(userId).build())
                .item(Item.builder().id(itemId).build())
                .status("RENTED")
                .rentedAt(now)
                // - 반납 예정일은 마지막 대여일의 23:59:59
                .returnDueAt(today.plusDays(Reservation.RENTAL_DAYS).atTime(23, 59, 59))
                .build();
        rentalRepository.save(rental);
        MutationLog.success("RENT", "RENTAL", rental.getId(), userId);

        Reservation reservation = Reservation.startingOn(today);
        reservation.setUserId(userId);
        reservation.setItemId(itemId);
        reservation.setRentalId(rental.getId());
        reservation.setStatus("IN_USE");
        reservation.setCreatedAt(now);
        reservationRepository.save(reservation);

        Item item = itemService.detail(itemId);
        notificationService.notifyBrand(item.getBrand().getId(), item.getName() + " 대여 주문이 들어왔습니다. 배송을 준비해 주세요.",
                "/brand/delivery/list", "RENT:" + rental.getId());
    }

    @Override
    public int countActiveRentalsByUserId(Long userId) {
        return rentalRepository.countActiveRentalsByUserId(userId);
    }

    @Override
    @Transactional
    public int completeDelivery(Long rentalId) {
        Rental rental = resourceAccess.requireRentalOwner(rentalId);
        int result = rentalRepository.updateDelivered(rentalId);
        if (result > 0) {
            MutationLog.success("DELIVER", "RENTAL", rentalId, resourceAccess.requireBrandId());
            notificationService.notifyUser(rental.getUser().getId(), rental.getItem().getName() + " 배송이 완료되었습니다.",
                    "/user/mypage/detail", "DELIVERED:" + rentalId);
        }
        return result;
    }
}
