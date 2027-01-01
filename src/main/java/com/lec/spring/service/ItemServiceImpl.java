package com.lec.spring.service;

import com.lec.spring.domain.PageResult;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import com.lec.spring.domain.Item;
import com.lec.spring.repository.ItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@Service
public class ItemServiceImpl implements ItemService {

    private static final int PAGE_SIZE = 9;   // 3개씩 3줄

    private final ItemRepository itemRepository;
    private final ReservationService reservationService;
    private final WaitlistAllocator waitlistAllocator;
    private final TransactionTemplate transactionTemplate;

    public ItemServiceImpl(ItemRepository itemRepository, ReservationService reservationService,
                           WaitlistAllocator waitlistAllocator, PlatformTransactionManager transactionManager) {
        this.itemRepository = itemRepository;
        this.reservationService = reservationService;
        this.waitlistAllocator = waitlistAllocator;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public PageResult<Item> list(String category, String keyword, int page) {
        return PageResult.of(page, PAGE_SIZE, (limit, offset) -> itemRepository.findPage(category, keyword, limit, offset));
    }

    @Override
    public void save(Item item) {
        item.setIsAvailable(true);
        item.setIsExist(true);
        itemRepository.save(item);
    }

    @Override
    public List<Item> findByBrandId(Long brandId) {
        return itemRepository.findByBrandId(brandId);
    }

    @Override
    public Item detail(Long id) {
        Item item = itemRepository.findById(id);
        if (item == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND");
        return item;
    }

    @Override
    public int update(Item item) {
        // - 저장과 차례 배정을 한 트랜잭션으로 묶음. 나눠 두면 중지가 풀린 뒤 배정 전에 다른 회원이 같은 날짜를 먼저 잡을 수 있음
        // - 상품 잠금이 첫 문장. 예약·취소와 순서가 정해짐. 배정이 실패하면 저장도 함께 취소되어 중지 상태가 남음
        return LockRetry.run(() -> transactionTemplate.execute(status -> {
            itemRepository.lockById(item.getId());
            int updated = itemRepository.update(item);
            if (updated > 0 && !Boolean.TRUE.equals(item.getIsPaused())) waitlistAllocator.offerNext(item.getId());
            return updated;
        }));
    }

    @Override
    public int claim(Long id) {
        return itemRepository.claim(id);
    }

    @Override
    public int markAsNotExist(Long id) {
        int updated = itemRepository.markAsNotExist(id);
        // - 상태 변경이 끝난 뒤 남은 예약 취소 (트랜잭션 밖에서 실행)
        if (updated > 0) reservationService.cancelAllOfItem(id);
        return updated;
    }

    @Override
    public void reopen(Long itemId) {
        itemRepository.reopen(itemId);
    }

    @Override
    public boolean isRented(Long itemId) {
        return itemRepository.isRented(itemId);
    }


}
