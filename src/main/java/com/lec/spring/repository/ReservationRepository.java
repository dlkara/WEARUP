package com.lec.spring.repository;

import com.lec.spring.domain.Reservation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Mapper
public interface ReservationRepository {

    // 예약 등록
    int save(Reservation reservation);

    // 기간이 겹치거나 정비 기간에 걸리는 예약 중 가장 이른 것 하나. 없으면 null
    Reservation findBlocking(@Param("itemId") Long itemId, @Param("from") LocalDate from, @Param("to") LocalDate to);

    // 반납 처리: 사용 중인 예약을 끝내고 정비 기간 마지막 날을 다시 정함
    int finish(@Param("rentalId") Long rentalId, @Param("blockedUntil") LocalDate blockedUntil);

    // 이번 주(weekStart~weekEnd)에 쓴 대여 횟수: 대여 내역과 확정된 예약을 합침
    int countUsed(@Param("userId") Long userId, @Param("paidAt") LocalDateTime paidAt,
                  @Param("weekStart") LocalDate weekStart, @Param("weekEnd") LocalDate weekEnd);
}
