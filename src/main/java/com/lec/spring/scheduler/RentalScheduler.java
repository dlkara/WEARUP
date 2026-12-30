package com.lec.spring.scheduler;

import com.lec.spring.service.NotificationService;
import com.lec.spring.service.RentalService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RentalScheduler {
    private final RentalService rentalService;
    private final NotificationService notificationService;

    // - 브랜드가 대여 목록을 열지 않아도 연체가 표시되도록 매시 5분에 갱신
    @Scheduled(cron = "0 5 * * * *", zone = "Asia/Seoul")
    public void markOverdue() {
        rentalService.updateOverdueStatus();
        notificationService.notifyReturns();
    }

    @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Seoul")
    public void deleteOldNotifications() {
        notificationService.deleteOld();
    }
}
