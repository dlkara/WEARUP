package com.lec.spring.service;

import java.time.LocalDate;

public interface ReservationService {

    // 날짜가 속한 주(결제일부터 7일 단위)에 회원이 쓴 대여 횟수
    int usedCount(Long userId, LocalDate date);
}
