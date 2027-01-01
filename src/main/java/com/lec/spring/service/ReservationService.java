package com.lec.spring.service;

import com.lec.spring.domain.Reservation;
import com.lec.spring.domain.User;

import java.time.LocalDate;
import java.util.List;

public interface ReservationService {

    // 날짜가 속한 주(결제일부터 7일 단위)에 회원이 쓴 대여 횟수
    int usedCount(Long userId, LocalDate date);

    // 미래 날짜 예약 (대여 기간 7일, 정비 2일). 상품·회원을 잠근 뒤 판정
    void reserve(Long userId, Long itemId, LocalDate startDate, User delivery);

    // 회원 본인 예약 취소. 시작 전인 것만
    void cancel(Long reservationId);

    // 계정 탈퇴·정지: 회원의 아직 끝나지 않은 예약 전부 취소
    void cancelAllOfUser(Long userId);

    // 상품 삭제: 그 상품의 예약 전부 취소
    void cancelAllOfItem(Long itemId);

    // 브랜드 탈퇴: 브랜드 상품의 예약 전부 취소
    void cancelAllOfBrand(Long brandId);

    // 달력: 대여 가능한 시작일 범위와 막힌 날짜 목록. userId가 null이면 비회원
    Calendar calendar(Long itemId, Long userId);

    // 회원 본인 예약 목록 (시작일 내림차순)
    List<Reservation> findMine(Long userId);

    // 브랜드가 배송 준비할 확정 예약 (시작일 오름차순)
    List<Reservation> findUpcomingOfBrand(Long brandId);

    // - today: 오늘, lastDay: 예약할 수 있는 마지막 날, unavailable: 시작일로 고를 수 없는 날,
    //   quotaFull: 상품은 비어 있지만 회원의 이번 주 횟수를 다 쓴 날 (unavailable과 겹치지 않음)
    record Calendar(LocalDate today, LocalDate lastDay, List<LocalDate> unavailable, List<LocalDate> quotaFull) { }
}
