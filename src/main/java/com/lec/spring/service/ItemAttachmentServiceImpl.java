package com.lec.spring.service;

import com.lec.spring.domain.ItemAttachment;
import com.lec.spring.repository.ItemAttachmentRepository;
import com.lec.spring.domain.Item;
import com.lec.spring.security.ResourceAccess;
import com.lec.spring.security.MutationLog;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ItemAttachmentServiceImpl implements ItemAttachmentService {

    private final ItemAttachmentRepository itemAttachmentRepository;
    private final ResourceAccess resourceAccess;
    private final FileStorageService fileStorageService;
    @Value("${app.upload.path.item}")
    private String uploadDirItem;

    public ItemAttachmentServiceImpl(ItemAttachmentRepository itemAttachmentRepository, ResourceAccess resourceAccess, FileStorageService fileStorageService) {
        this.itemAttachmentRepository = itemAttachmentRepository;
        this.resourceAccess = resourceAccess;
        this.fileStorageService = fileStorageService;
    }

    @Override
    public int save(ItemAttachment file) {
        return itemAttachmentRepository.save(file);
    }

    @Override
    public List<ItemAttachment> findByItemId(Long itemId) {
        return itemAttachmentRepository.findByItemId(itemId);
    }

    @Override
    public ItemAttachment findById(Long id) {
        return itemAttachmentRepository.findById(id);
    }

    @Override
    public int deleteById(Long id) {
        ItemAttachment file = itemAttachmentRepository.findById(id);
        if (file != null) {
            // - 파일을 지우기 전에 DB 상품의 소유 브랜드 확인
            Item item = resourceAccess.requireItemOwner(file.getItemId());
            fileStorageService.delete(uploadDirItem, file.getFilename());
            // - 파일 처리 후 DB 첨부 정보 삭제
            // - DB 실패 시 파일 복구는 별도 보완 필요
            int result = itemAttachmentRepository.deleteById(file);
            if (result > 0) MutationLog.success("DELETE", "ITEM_ATTACHMENT", id, item.getBrand().getId());
            return result;
        }
        return 0;
    }
}
