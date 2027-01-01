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

    public ItemServiceImpl(ItemRepository itemRepository) {
        this.itemRepository = itemRepository;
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
        return itemRepository.update(item);
    }

    @Override
    public int claim(Long id) {
        return itemRepository.claim(id);
    }

    @Override
    public int markAsNotExist(Long id) {
        return itemRepository.markAsNotExist(id);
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
