package com.lec.spring.repository;

import com.lec.spring.domain.Waitlist;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;

@Mapper
public interface WaitlistRepository {

    // 대기 등록
    int save(Waitlist waitlist);

    // 대기 한 건 조회 (잠금 전에 상품 번호를 얻을 때 사용. 상태 판정은 잠근 뒤에 다시 함)
    Waitlist findById(Long id);

    // 상품의 WAITING 대기를 신청 순서대로 (차례 배정 순서)
    List<Waitlist> findWaitingOfItem(@Param("itemId") Long itemId);

    // 상품 한 개에 WAITING이 남아 있는 상품 번호 (시작 작업이 빠진 배정을 다시 시도할 때 사용)
    List<Long> findItemIdsWithWaiting();

    // WAITING -> OFFERED. 0행이면 다른 작업이 먼저 처리한 것
    int markOffered(@Param("id") Long id);

    // 차례가 온 대기에 예약 번호를 연결
    int linkReservation(@Param("id") Long id, @Param("reservationId") Long reservationId);

    // 예약 번호로 찾은 OFFERED 대기를 새 상태로 (수락·거절·만료·취소)
    int closeByReservation(@Param("reservationId") Long reservationId, @Param("status") String status);

    // WAITING -> 다른 상태 (취소·만료). WAITING일 때만 반영
    int changeWaiting(@Param("id") Long id, @Param("toStatus") String toStatus);

    // 시작일이 지난 WAITING은 만료 (한 번의 UPDATE)
    int expireStale(@Param("today") LocalDate today);

    // 회원이 상품 날짜에 미결 대기를 가졌는지 (WAITING·OFFERED)
    int countOpenOfUserOnDate(@Param("userId") Long userId, @Param("itemId") Long itemId,
                              @Param("startDate") LocalDate startDate);

    // 회원의 미결 대기 수 (WAITING·OFFERED, 오늘 이후 시작일만)
    int countOpenOfUser(@Param("userId") Long userId, @Param("today") LocalDate today);

    // 같은 회원이 같은 상품·날짜에 대기 중이면 취소 (예약이 성공했을 때)
    int cancelWaitingOfUserOnDate(@Param("userId") Long userId, @Param("itemId") Long itemId,
                                  @Param("startDate") LocalDate startDate);

    // 회원의 WAITING 대기 (탈퇴 때 정리). 상품 번호와 함께
    List<Waitlist> findWaitingOfUser(@Param("userId") Long userId);

    // 브랜드 상품의 WAITING 대기 (브랜드 종료 때 정리)
    List<Waitlist> findWaitingOfBrand(@Param("brandId") Long brandId);

    // 회원이 한 상품에서 미결 대기(WAITING·OFFERED)의 시작일 (달력 표시용, 오늘 이후)
    List<LocalDate> findOpenDatesOfUserItem(@Param("userId") Long userId, @Param("itemId") Long itemId,
                                            @Param("today") LocalDate today);

    // 회원 화면: 오늘 이후 시작하는 WAITING 대기 목록 (앞선 대기 수 포함)
    List<Waitlist> findMine(@Param("userId") Long userId, @Param("today") LocalDate today);
}
