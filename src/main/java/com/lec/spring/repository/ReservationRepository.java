package com.lec.spring.repository;

import com.lec.spring.domain.Reservation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface ReservationRepository {

    // 예약 등록
    int save(Reservation reservation);

    // 예약 한 건 조회 (잠금 전에 ID를 얻을 때 사용. 상태 판정은 잠근 뒤에 다시 함)
    Reservation findById(Long id);

    // 기간이 겹치거나 정비 기간에 걸리는 예약 중 가장 이른 것 하나. 없으면 null
    // - 사용 중인 예약은 오늘 기준 정비 2일까지 막힌 것으로 봄 (기한이 지나도 계속 막힘)
    Reservation findBlocking(@Param("itemId") Long itemId, @Param("from") LocalDate from,
                             @Param("to") LocalDate to, @Param("today") LocalDate today);

    // 달력용: 범위와 겹치는 막힌 예약 전부를 한 번에 조회
    List<Reservation> findBlockingInRange(@Param("itemId") Long itemId, @Param("from") LocalDate from,
                                          @Param("to") LocalDate to, @Param("today") LocalDate today);

    // 반납 처리: 사용 중인 예약을 끝내고 정비 기간 마지막 날을 다시 정함
    int finish(@Param("rentalId") Long rentalId, @Param("blockedUntil") LocalDate blockedUntil);

    // 오늘 이후 다음 예약 시작일 (반납 후 정비 기간이 이 날 전까지만 가도록 할 때 사용). 없으면 null
    LocalDate findNextStart(@Param("itemId") Long itemId, @Param("today") LocalDate today);

    // 이번 주(weekStart~weekEnd)에 쓴 대여 횟수: 대여 내역과 확정된 예약을 합침
    int countUsed(@Param("userId") Long userId, @Param("paidAt") LocalDateTime paidAt,
                  @Param("weekStart") LocalDate weekStart, @Param("weekEnd") LocalDate weekEnd);

    // 확정 예약 취소. 아직 시작 전인 본인 예약만 (0행이면 이미 시작됐거나 취소된 것)
    int cancelUpcoming(@Param("id") Long id, @Param("userId") Long userId,
                       @Param("reason") String reason, @Param("today") LocalDate today);

    // 아직 끝나지 않은 예약(HELD/CONFIRMED)을 취소. 상품 삭제·회원 탈퇴 등 일괄 취소용
    int cancelOpen(@Param("id") Long id, @Param("reason") String reason);

    // 상태를 바꿈. fromStatus가 맞을 때만 (동시에 들어온 변경을 한 번만 반영)
    int changeStatus(@Param("id") Long id, @Param("fromStatus") String fromStatus,
                     @Param("toStatus") String toStatus, @Param("reason") String reason);

    // 대여 시작: 확정 예약을 사용 중으로 바꾸고 대여 내역을 연결
    int linkRental(@Param("id") Long id, @Param("rentalId") Long rentalId);

    // 시작일이 된 확정 예약 ID (스케줄러가 한 건씩 처리)
    List<Long> findDueIds(@Param("today") LocalDate today);

    // 상품·회원·브랜드 기준으로 아직 끝나지 않은 예약(HELD/CONFIRMED) ID
    List<Long> findOpenIdsByItem(@Param("itemId") Long itemId);
    List<Long> findOpenIdsByUser(@Param("userId") Long userId);
    List<Long> findOpenIdsByBrand(@Param("brandId") Long brandId);

    // 정지·탈퇴 회원이 아직 HELD로 쥐고 있는 예약의 회원 ID (매분 작업이 거둠)
    List<Long> findHeldUserIdsNotActive();

    // 차례가 온 예약(HELD) 중 수락 시간이 지난 것의 ID
    List<Long> findExpiredHeldIds(@Param("now") LocalDateTime now);

    // 수락: HELD를 확정으로 바꾸고 이번 주 횟수에 들어가도록 생성 시각을 다시 찍음. HELD일 때만
    int confirmHeld(@Param("id") Long id, @Param("now") LocalDateTime now);

    // 회원 본인 예약 목록 (최근 시작일 순)
    List<Reservation> findMine(@Param("userId") Long userId);

    // 브랜드가 배송 준비할 확정 예약 (시작일 순). 회원 이름만 포함
    List<Reservation> findUpcomingOfBrand(@Param("brandId") Long brandId);
}
