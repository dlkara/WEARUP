package com.lec.spring.service;

import com.lec.spring.domain.RefundForm;
import com.lec.spring.domain.RefundRequest;

import java.util.List;

public interface RefundService {
    // 포인트를 차감하고 환급 신청 저장
    void request(Long userId, RefundForm form);

    List<RefundRequest> findByUserId(Long userId);

    // 관리자 화면용 목록
    List<RefundRequest> findRecent();

    // 완료 처리. 데모이므로 실제 지급은 없음
    void complete(Long id);

    // 반려하고 포인트 반환
    void reject(Long id);
}
