package com.lec.spring.domain;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class Notification {
    private Long id;
    private Long userId;    // 회원이 받는 알림
    private Long brandId;   // 브랜드가 받는 알림
    private String message;
    private String link;
    private String dedupeKey;
    private LocalDateTime createdAt;
    private LocalDateTime readAt;
}
