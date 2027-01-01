package com.lec.spring.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * - 같은 상품·같은 날짜가 막혀 있을 때 신청 순서대로 기다리는 한 건
 * - OFFERED가 되면 reservationId의 HELD 예약으로 차례를 보여 줌
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Waitlist {

    private Long id;
    private Long userId;
    private Long itemId;
    private LocalDate startDate;
    private String status;        // WAITING, OFFERED, ACCEPTED, EXPIRED, CANCELLED
    private Long reservationId;
    private LocalDateTime createdAt;
    // - 화면 표시용 (조인과 집계로 채움)
    private String itemName;
    private Integer ahead;        // 같은 상품·같은 날짜에서 앞선 대기 수 (WAITING만)
}
