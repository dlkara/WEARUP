package com.lec.spring.repository;

import org.apache.ibatis.annotations.Param;
import com.lec.spring.domain.Brand;
import com.lec.spring.domain.User;

import java.util.List;

public interface BrandRepository {

    // 브랜드 username 조회
    Brand findByUsername(String username);

    // Brand 정보 저장
    int save(Brand brand);

    // 브랜드 ID 로 삭제 (비활성화)
    int delete(Long id);

    // 브랜드 id 조회
    Brand findById(Long id);

    // 정보 수정
    int update(Brand brand);

    // is_actived true -> false
    int deactivate(Long id);

    // 관리자 화면용 목록. 승인 대기 중인 브랜드를 먼저 조회
    List<Brand> findForReview();

    // 대기 중이거나 반려한 브랜드 승인. 이미 승인했으면 0
    int approve(Long id);

    // 대기 중인 브랜드만 반려. 이미 처리했으면 0
    int reject(Long id);

    int updatePassword(@Param("id") Long id, @Param("password") String password);
}
