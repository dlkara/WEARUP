package com.lec.spring.service;

import com.lec.spring.domain.Reservation;
import com.lec.spring.domain.User;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * - 대여와 예약이 같이 쓰는 규칙 문구와 계산. 빈이 아니라서 서비스 사이에 순환 의존이 생기지 않음
 */
public final class BookingRules {

    public static final String LIMIT_MESSAGE = "대여할 수 없습니다. 구독 기간과 남은 대여 횟수를 확인해 주세요.";
    public static final String OVERLAP_MESSAGE = "이 기간에는 이미 예약이 있습니다.";
    // - 구독 기간은 결제일부터 28일 (결제일 포함 27일째까지)
    public static final int SUBSCRIPTION_LAST_OFFSET = 27;
    // - 예약 한 건이 상품을 막는 날 수: 대여 7일 + 정비 2일. 시작일 포함 9일 뒤까지 겹치면 충돌
    public static final int SPAN_DAYS = Reservation.RENTAL_DAYS + Reservation.CLEANING_DAYS;
    // - 대기 한 회원이 열 수 있는 미결 대기 수 (대기중 + 수락 대기 합산, 오늘 이후 시작일만)
    public static final int WAIT_LIMIT = 5;
    // - 차례가 온 뒤 수락 제한 시간. 시작일 자정을 넘기지 않음
    public static final int HOLD_HOURS = 24;
    // - 시작일 자정까지 이 시간 이상 남아야 차례를 주거나 대기를 받음
    public static final int MIN_HOLD_HOURS = 2;

    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("M월 d일");
    private static final DateTimeFormatter MONTH_DAY_TIME = DateTimeFormatter.ofPattern("M월 d일 HH:mm");

    private BookingRules() { }

    // - 막힌 예약을 만났을 때 회원에게 보여줄 문구. 정비 중이면 언제부터 빌릴 수 있는지 안내
    public static String blockingMessage(Reservation blocking) {
        if ("DONE".equals(blocking.getStatus())) {
            LocalDate available = blocking.getBlockedUntil().plusDays(1);
            return "정비 중인 상품입니다. " + available.format(MONTH_DAY) + "부터 대여할 수 있습니다.";
        }
        return OVERLAP_MESSAGE;
    }

    // - 시작일 기준으로 상품이 막히는 마지막 날
    public static LocalDate occupiedUntil(LocalDate start) {
        return start.plusDays(SPAN_DAYS);
    }

    // - 구독 마지막 날: 결제일 포함 28일째 전날 (ACTIVE_PLAN 판정과 같은 기준)
    public static LocalDate lastSubscriptionDay(User user) {
        return user.getPaidAt().toLocalDate().plusDays(SUBSCRIPTION_LAST_OFFSET);
    }

    // - 차례가 온 대기의 수락 제한 시각. 지금부터 24시간이지만 시작일 자정을 넘지 않음
    // - 시작일 자정까지 2시간 미만이면 null (차례를 주지도, 대기를 받지도 않음)
    public static LocalDateTime holdExpiry(LocalDateTime now, LocalDate start) {
        LocalDateTime startOfDay = start.atStartOfDay();
        if (startOfDay.isBefore(now.plusHours(MIN_HOLD_HOURS))) return null;
        LocalDateTime dayLimit = now.plusHours(HOLD_HOURS);
        return dayLimit.isBefore(startOfDay) ? dayLimit : startOfDay;
    }

    public static String monthDayTime(LocalDateTime time) {
        return time.format(MONTH_DAY_TIME);
    }

    // - 취소 사유 코드를 회원과 브랜드 화면에 보이는 문장으로
    public static String cancelReasonText(String reason) {
        return switch (reason == null ? "" : reason) {
            case ReservationServiceImpl.REASON_USER -> "회원이 취소함";
            case ReservationServiceImpl.REASON_ITEM_DELETED -> "상품이 삭제됨";
            case ReservationServiceImpl.REASON_BRAND_CLOSED -> "브랜드 운영 종료";
            case ReservationServiceImpl.REASON_ACCOUNT_CLOSED -> "회원 계정 정지 또는 탈퇴";
            case ReservationServiceImpl.REASON_NOT_RETURNED -> "이전 대여가 아직 반납되지 않음";
            case ReservationServiceImpl.REASON_NOT_ELIGIBLE -> "구독 상태 또는 이번 주 횟수를 확인할 수 없음";
            case ReservationServiceImpl.REASON_MISSED -> "대여 시작일이 지나 자동 취소됨";
            case ReservationServiceImpl.REASON_DECLINED -> "회원이 차례를 거절함";
            default -> reason;
        };
    }

    public static String monthDay(LocalDate date) {
        return date.format(MONTH_DAY);
    }
}
