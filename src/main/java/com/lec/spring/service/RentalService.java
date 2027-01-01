package com.lec.spring.service;
import com.lec.spring.domain.User;
import com.lec.spring.domain.Rental;
import java.util.List;

public interface RentalService {

    // 유저의 대여 목록
    List<Rental> findAllByUserId(Long userId);

    // 브랜드 등록 아이템 대여 목록
    List<Rental> findRentalsByBrandId(Long brandId);

    // 반납 처리
    void updateReturned(Long rentalId);

    // 연체 상태 갱신
    void updateOverdueStatus();

    // 대여 등록. 상품·횟수 확인부터 배송지 저장까지 한 번에 처리
    void rentItem(Long userId, Long itemId, User delivery);

    // 유저의 현재 대여중인 상품 개수 조회
    int countActiveRentalsByUserId(Long userId);

    // 예약 시작일이 된 확정 예약을 대여로 바꿈 (매분 실행. 한 건씩 독립 처리)
    void startDueReservations();

    // 배송완료 처리
    int completeDelivery(Long rentalId);
}
