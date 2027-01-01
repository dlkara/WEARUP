package com.lec.spring.service;

import com.lec.spring.domain.User;
import com.lec.spring.repository.ReservationRepository;
import com.lec.spring.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

@Service
@RequiredArgsConstructor
public class ReservationServiceImpl implements ReservationService {

    private final ReservationRepository reservationRepository;
    private final UserRepository userRepository;

    @Override
    public int usedCount(Long userId, LocalDate date) {
        User user = userRepository.findById(userId);
        if (user == null || user.getPaidAt() == null) return 0;

        // - 주 단위 경계는 결제일 기준. 스케줄러가 며칠 쉬어도 날짜로 바로 계산
        LocalDate paidDay = user.getPaidAt().toLocalDate();
        long days = ChronoUnit.DAYS.between(paidDay, date);
        LocalDate weekStart = paidDay.plusDays(7 * Math.floorDiv(days, 7));
        LocalDate weekEnd = weekStart.plusDays(6);
        return reservationRepository.countUsed(userId, user.getPaidAt(), weekStart, weekEnd);
    }
}
