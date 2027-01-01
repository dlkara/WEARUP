package com.lec.spring.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * - 상품이 대여 기간과 정비 기간 동안 막혀 있음을 나타내는 예약
 * - blockedUntil까지는 다른 회원이 같은 상품을 예약할 수 없음
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Reservation {

    public static final int RENTAL_DAYS = 7;
    public static final int CLEANING_DAYS = 2;

    private Long id;
    private Long userId;
    private Long itemId;
    private Long rentalId;
    private LocalDate startDate;
    private LocalDate endDate;        // 반납 예정일
    private LocalDate blockedUntil;   // 정비 기간을 포함해 막히는 마지막 날
    private String status;
    private LocalDateTime holdExpiresAt;
    private String cancelReason;
    private LocalDateTime createdAt;

    // - 시작일부터 7일 대여하고 그 뒤 2일 정비
    public static Reservation startingOn(LocalDate start) {
        LocalDate end = start.plusDays(RENTAL_DAYS);
        return Reservation.builder()
                .startDate(start)
                .endDate(end)
                .blockedUntil(end.plusDays(CLEANING_DAYS))
                .build();
    }
}
