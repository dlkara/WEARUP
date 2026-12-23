package com.lec.spring.service;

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

    @Autowired
    public RentalServiceImpl(RentalRepository rentalRepository, ItemService itemService, UserRepository userRepository, ResourceAccess resourceAccess) {
        this.rentalRepository = rentalRepository;
        this.itemService = itemService;
        this.userRepository = userRepository;
        this.resourceAccess = resourceAccess;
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
    public void rentItem(Rental rental) {
        rentalRepository.save(rental); // 대여 등록
        userRepository.increaseRentalCount(rental.getUser().getId()); // ← rental_cnt 증가
    }

    @Override
    public int countActiveRentalsByUserId(Long userId) {
        return rentalRepository.countActiveRentalsByUserId(userId);
    }

    @Override
    public int completeDelivery(Long rentalId) {
        resourceAccess.requireRentalOwner(rentalId);
        int result = rentalRepository.updateDelivered(rentalId);
        if (result > 0) MutationLog.success("DELIVER", "RENTAL", rentalId, resourceAccess.requireBrandId());
        return result;
    }
}
