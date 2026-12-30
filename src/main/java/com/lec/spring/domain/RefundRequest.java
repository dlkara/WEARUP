package com.lec.spring.domain;

import lombok.Data;
import lombok.ToString;

import java.time.LocalDateTime;

// - 포인트 환급 신청 1건
@Data
public class RefundRequest {
    private Long id;
    private Long userId;
    private String username;
    private Integer amount;
    private String bankName;
    @ToString.Exclude
    private String holder;
    @ToString.Exclude
    private String accountNumber;
    private String status;   // REQUESTED, COMPLETED, REJECTED
    private LocalDateTime requestedAt;
    private LocalDateTime processedAt;

    public String getStatusLabel() {
        return switch (status) {
            case "COMPLETED" -> "지급 완료";
            case "REJECTED" -> "반려";
            default -> "신청됨";
        };
    }
}
