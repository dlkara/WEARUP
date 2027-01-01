package com.lec.spring.service;

import com.lec.spring.domain.PageResult;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import com.lec.spring.domain.Item;
import com.lec.spring.repository.ItemRepository;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@Service
public class ItemServiceImpl implements ItemService {

    private static final int PAGE_SIZE = 9;   // 3개씩 3줄

    private final ItemRepository itemRepository;
    private final ReservationService reservationService;

    public ItemServiceImpl(ItemRepository itemRepository, ReservationService reservationService) {
        this.itemRepository = itemRepository;
        this.reservationService = reservationService;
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
        int updated = itemRepository.update(item);
        // - 중지가 풀렸으면 대기 순서대로 차례를 줌 (별도 트랜잭션. 실패해도 저장은 유지)
        if (updated > 0 && !Boolean.TRUE.equals(item.getIsPaused())) reservationService.offerWaiting(item.getId());
        return updated;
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
