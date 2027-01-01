package com.lec.spring.util;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * - 대여 날짜 계산은 서버와 DB 위치와 관계없이 한국 시간으로 통일
 */
public final class KoreaTime {

    public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private KoreaTime() {}

    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    // - DATETIME은 소수점 이하를 반올림하므로 자정 직전 시각이 다음 날로 저장되지 않게 초 단위로 자름
    public static LocalDateTime now() {
        return LocalDateTime.now(ZONE).truncatedTo(ChronoUnit.SECONDS);
    }
}
