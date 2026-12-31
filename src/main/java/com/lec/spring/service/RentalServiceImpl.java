package com.lec.spring.service;

import com.lec.spring.domain.User;
import com.lec.spring.domain.Item;
import com.lec.spring.domain.Rental;
import com.lec.spring.repository.RentalRepository;
import com.lec.spring.repository.UserRepository;
import com.lec.spring.security.MutationLog;
import com.lec.spring.security.ResourceAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class RentalServiceImpl implements RentalService {

    private final RentalRepository rentalRepository;
    private final ItemService itemService;
    private final UserRepository userRepository;
    private final ResourceAccess resourceAccess;
    private final NotificationService notificationService;

    @Autowired
    public RentalServiceImpl(RentalRepository rentalRepository, ItemService itemService, UserRepository userRepository,
                             ResourceAccess resourceAccess, NotificationService notificationService) {
        this.rentalRepository = rentalRepository;
        this.itemService = itemService;
        this.userRepository = userRepository;
        this.resourceAccess = resourceAccess;
        this.notificationService = notificationService;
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
    @Transactional
    public void updateReturned(Long rentalId) {
        Rental rental = resourceAccess.requireRentalOwner(rentalId);
        // - 이미 반납된 건을 다시 보내 현재 대여 중인 상품이 대여 가능으로 바뀌지 않게 함
        if (rentalRepository.updateReturned(rentalId) == 0) return;
        itemService.setAvailable(rental.getItem().getId(), true);
        MutationLog.success("RETURN", "RENTAL", rentalId, resourceAccess.requireBrandId());
    }

    @Override
    public void updateOverdueStatus() {
        rentalRepository.updateOverdue();
    }


    @Override
    @Transactional
    public void rentItem(Long userId, Long itemId, User delivery) {
        // - 먼저 조회하고 판단하면 동시 요청이 함께 통과하므로 UPDATE 결과 행 수로 판정
        if (itemService.claim(itemId) == 0) {
            throw new RentalRejectedException("이미 대여 중이거나 더 이상 대여할 수 없는 상품입니다.");
        }
        if (userRepository.useRental(userId) == 0) {
            throw new RentalRejectedException("대여할 수 없습니다. 구독 기간과 남은 대여 횟수를 확인해 주세요.");
        }

        delivery.setId(userId);
        userRepository.updateUserAddress(delivery);
        userRepository.updateUserPhoneNum(delivery);

        Rental rental = Rental.builder()
                .user(User.builder().id(userId).build())
                .item(Item.builder().id(itemId).build())
                .status("RENTED")
                .build();
        rentalRepository.save(rental);
        MutationLog.success("RENT", "RENTAL", rental.getId(), userId);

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
