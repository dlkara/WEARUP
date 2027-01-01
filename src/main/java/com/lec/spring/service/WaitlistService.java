package com.lec.spring.service;

import com.lec.spring.domain.Waitlist;

import java.time.LocalDate;
import java.util.List;

public interface WaitlistService {

    // 막힌 날짜에 대기 신청. 대기 순서는 신청 순
    void join(Long userId, Long itemId, LocalDate startDate);

    // 회원 본인 대기 취소 (대기 중인 것만)
    void cancelWaiting(Long waitlistId);

    // 차례가 온 예약 수락. 수락 시간 안이고 이번 주 횟수가 남아 있어야 확정
    void accept(Long reservationId);

    // 차례가 온 예약 거절. 다음 대기에게 차례가 넘어감
    void decline(Long reservationId);

    // 매분 작업: 수락 시간 지난 차례 만료, 지난 대기 만료, 비어 있는데 남은 대기 배정
    void sweep();

    // 회원 본인 대기 목록 (오늘 이후 시작, 신청 순)
    List<Waitlist> findMine(Long userId);
}
