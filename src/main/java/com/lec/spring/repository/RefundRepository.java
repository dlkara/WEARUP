package com.lec.spring.repository;

import com.lec.spring.domain.RefundRequest;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface RefundRepository {
    int save(RefundRequest refund);

    RefundRequest findById(Long id);

    List<RefundRequest> findByUserId(Long userId);

    // 처리할 신청을 먼저, 처리한 신청은 최근 순으로 조회
    List<RefundRequest> findRecent();

    // 아직 처리하지 않은 신청만 변경. 이미 처리했으면 0
    int process(@Param("id") Long id, @Param("status") String status);
}
