package com.lec.spring.scheduler;

import com.lec.spring.service.NotificationService;
import com.lec.spring.service.RentalService;
import com.lec.spring.service.WaitlistService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class RentalScheduler {
    private final RentalService rentalService;
    private final NotificationService notificationService;
    private final WaitlistService waitlistService;

    // - 브랜드가 대여 목록을 열지 않아도 연체가 표시되도록 매시 5분에 갱신
    @Scheduled(cron = "0 5 * * * *", zone = "Asia/Seoul")
    public void markOverdue() {
        rentalService.updateOverdueStatus();
        notificationService.notifyReturns();
    }

    // - 예약 시작일 처리. 매분 실행해 서버가 잠시 내려갔다 올라와도 그날 안에 따라잡음
    @Scheduled(cron = "0 * * * * *", zone = "Asia/Seoul")
    public void startReservations() {
        rentalService.startDueReservations();
    }

    // - 수락 시간이 지난 차례 만료와 빈 날짜의 배정을 매분 확인 (서버가 잠시 내려가도 다음 분에 따라잡음)
    @Scheduled(cron = "0 * * * * *", zone = "Asia/Seoul")
    public void sweepWaitlist() {
        waitlistService.sweep();
    }

    @Scheduled(cron = "0 30 4 * * *", zone = "Asia/Seoul")
    public void deleteOldNotifications() {
        notificationService.deleteOld();
    }
}
