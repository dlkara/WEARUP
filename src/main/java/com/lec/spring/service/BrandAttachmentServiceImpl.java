package com.lec.spring.service;

import com.lec.spring.domain.BrandAttachment;
import com.lec.spring.repository.BrandAttachmentRepository;
import com.lec.spring.security.MutationLog;
import com.lec.spring.security.ResourceAccess;
import org.apache.ibatis.session.SqlSession;
import org.springframework.stereotype.Service;

import java.util.List;


@Service
public class BrandAttachmentServiceImpl implements BrandAttachmentService {

    private final BrandAttachmentRepository brandAttachmentRepository;
    private final ResourceAccess resourceAccess;

    public BrandAttachmentServiceImpl(SqlSession sqlSession, ResourceAccess resourceAccess) {
        this.brandAttachmentRepository = sqlSession.getMapper(BrandAttachmentRepository.class);
        this.resourceAccess = resourceAccess;
    }

    @Override
    public BrandAttachment findById(Long brandId) {
        return brandAttachmentRepository.findById(brandId);
    }

    @Override
    public List<BrandAttachment> findByBrandId(Long brandId) {
        return brandAttachmentRepository.findByBrandId(brandId);
    }

    @Override
    public void save(BrandAttachment attachment) {
        brandAttachmentRepository.save(attachment);
    }

    @Override
    public void deleteById(Long id) {
        BrandAttachment stored = resourceAccess.requireBrandAttachmentOwner(id);
        brandAttachmentRepository.deleteById(id);
        MutationLog.success("DELETE", "BRAND_ATTACHMENT", id, stored.getBrandId());
    }
}
