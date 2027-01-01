package com.lec.spring.service;

import com.lec.spring.domain.Authority;
import com.lec.spring.domain.Brand;
import com.lec.spring.repository.AuthorityRepository;
import com.lec.spring.repository.BrandRepository;
import com.lec.spring.repository.ItemRepository;
import com.lec.spring.security.MutationLog;
import lombok.RequiredArgsConstructor;
import org.apache.ibatis.session.SqlSession;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;

@Service
public class BrandServiceImpl implements BrandService {

    private final PasswordEncoder passwordEncoder;
    private final AuthorityRepository authorityRepository;
    private final BrandRepository brandRepository;
    private final ItemRepository itemRepository;
    private final NotificationService notificationService;
    private final ReservationService reservationService;

    public BrandServiceImpl(PasswordEncoder passwordEncoder, AuthorityRepository authorityRepository, SqlSession sqlSession, ItemRepository itemRepository,
                            NotificationService notificationService, ReservationService reservationService) {
        this.passwordEncoder = passwordEncoder;
        this.authorityRepository = authorityRepository;
        this.brandRepository = sqlSession.getMapper(BrandRepository.class);
        this.itemRepository = itemRepository;
        this.notificationService = notificationService;
        this.reservationService = reservationService;
    }

    // 브랜드 회원가입 처리
    // 비밀번호 암호화 후 저장. BRAND 권한은 INSERT 문에서 지정
    @Override
    public int register(Brand brand) {
        brand.setUsername(brand.getUsername());
        brand.setPassword(passwordEncoder.encode(brand.getPassword()));

        brandRepository.save(brand);

        return 1;
    }

    // ID 중복 여부 확인
    @Override
    public boolean isExist(String username) {
        return findByUsername(username) != null;
    }

    // username 으로 브랜드 정보 조회
    @Override
    public Brand findByUsername(String username) {
        return brandRepository.findByUsername(username);
    }

    // 브랜드 ID로 권한 목록 조회
    @Override
    public List<Authority> selectAuthoritiesById(Long id) {
        Brand brand = brandRepository.findById(id);
        return authorityRepository.findByUser(brand);
    }

    // ID 로 브랜드 조회
    @Override
    public Brand selectById(Long id) {
        return brandRepository.findById(id);
    }

    // 마이페이지 상세 정보 조회
    @Override
    public Brand myDetail(Long id) {
        return brandRepository.findById(id);
    }

    // 브랜드 정보 수정
    @Override
    public int myUpdate(Brand brand) {
        return brandRepository.update(brand);
    }

    // 브랜드 탈퇴 처리
    // 상품 정보 상태 (is_actived) 비활성화 처리
    @Override
    public int myDelete(Long id) {
        itemRepository.markAllItemsAsNotExistByBrandId(id);
        int updated = brandRepository.deactivate(id); // is_actived = false 처리
        // - 브랜드 상품에 남은 예약 취소. 상태 변경 뒤에 실행
        reservationService.cancelAllOfBrand(id);
        return updated;
    }

    @Override
    public List<Brand> findForReview() {
        return brandRepository.findForReview();
    }

    @Override
    public void approve(Long id, Long adminId) {
        requireChanged(brandRepository.approve(id));
        MutationLog.success("APPROVE", "BRAND", id, adminId);
        notificationService.notifyBrand(id, "브랜드 가입이 승인되었습니다. 상품을 등록해 보세요.", "/brand/item/write", "APPROVED:" + id);
    }

    @Override
    public void reject(Long id, Long adminId) {
        requireChanged(brandRepository.reject(id));
        MutationLog.success("REJECT", "BRAND", id, adminId);
    }

    // - 다른 관리자가 먼저 처리했거나 탈퇴한 브랜드
    private static void requireChanged(int rows) {
        if (rows == 0) throw new ResponseStatusException(HttpStatus.CONFLICT, "BRAND_ALREADY_PROCESSED");
    }
}
