package com.lec.spring.service;

// - 대여할 수 없는 이유를 화면에 그대로 보여주기 위한 예외. 던지면 대여 전체가 롤백됨
public class RentalRejectedException extends RuntimeException {
    public RentalRejectedException(String message) {
        super(message);
    }
}
