package com.lec.spring.domain;

import lombok.Data;

import java.time.LocalDateTime;

// - 포인트 환급 신청 1건. 데모이므로 실제로 지급하지 않고 계좌 정보도 받지 않음
@Data
public class RefundRequest {
    private Long id;
    private Long userId;
    private String username;
    private Integer amount;
    private String status;   // REQUESTED, COMPLETED, REJECTED
    private LocalDateTime requestedAt;
    private LocalDateTime processedAt;

    public String getStatusLabel() {
        return switch (status) {
            case "COMPLETED" -> "처리 완료";
            case "REJECTED" -> "반려";
            default -> "신청됨";
        };
    }
}
