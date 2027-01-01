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

    // 브랜드 탈퇴·상품 삭제 때 대기도 닫음 (cancelAllOfItem·cancelAllOfBrand에서 처리). 회원 탈퇴: 회원의 대기 전부 취소
    void closeWaitingOfUser(Long userId);

    // 상품을 다시 대여 가능하게 됐을 때 (중지 해제 등) 대기 순서대로 차례를 줌. 실패해도 예외를 던지지 않음
    void offerWaiting(Long itemId);

    // 달력: 대여 가능한 시작일 범위와 막힌 날짜 목록. userId가 null이면 비회원
    Calendar calendar(Long itemId, Long userId);

    // 회원 본인 예약 목록 (시작일 내림차순)
    List<Reservation> findMine(Long userId);

    // 브랜드가 배송 준비할 확정 예약 (시작일 오름차순)
    List<Reservation> findUpcomingOfBrand(Long brandId);

    // - today: 오늘, lastDay: 예약할 수 있는 마지막 날, unavailable: 시작일로 고를 수 없는 날,
    //   quotaFull: 상품은 비어 있지만 회원의 이번 주 횟수를 다 쓴 날 (unavailable과 겹치지 않음)
    //   waitable: 다른 회원 예약 때문에 막혀 대기를 신청할 수 있는 날 (unavailable에 포함)
    //   waiting: 회원이 대기 중이고 그 날이 실제로 막힌 날 (unavailable에 포함, waitable과 겹치지 않음).
    //            대기 중이어도 날짜가 비어 있으면 보통 날짜로 보이고 여기 들어가지 않음 (예약하면 대기는 닫힘)
    record Calendar(LocalDate today, LocalDate lastDay, List<LocalDate> unavailable, List<LocalDate> quotaFull,
                    List<LocalDate> waitable, List<LocalDate> waiting) { }
}
