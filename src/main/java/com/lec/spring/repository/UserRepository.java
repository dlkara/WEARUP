package com.lec.spring.repository;

import com.lec.spring.domain.User;
import org.apache.ibatis.annotations.Param;

public interface UserRepository {

    User findByUsername(String username);
    int save(User user); //사용자 등록

    // 소셜 계정으로 회원 조회
    User findBySocialAccount(@Param("provider") String provider, @Param("providerId") String providerId);

    User findById(Long id);

    void updateUserInfo(User user);

    // 포인트 차감
    int refundPoint(@Param("id") Long id, @Param("amount") Integer amount);



    //글 작성 시 포인트 지급
    // 포인트 증가
    int addPoint(@Param("id") Long id, @Param("amount") Integer amount);

    // 구독 중이고 남은 횟수가 있을 때만 대여 횟수 증가
    int useRental(Long userId);

    // 이번 주 사용 횟수로 rental_cnt를 맞춤
    int syncRentalCnt(@Param("id") Long id, @Param("count") int count);

    // 같은 회원의 요청을 차례로 처리하기 위한 잠금. 트랜잭션에서 가장 먼저 호출
    Long lockById(Long id);

    // 글을 삭제하면 지급한 포인트 회수
    int takePoint(@Param("id") Long id, @Param("amount") int amount);

    int updateStatusToDeleted(Long userId);

    // 회원 상태(status_account) 업데이트
    void updateStatusAccount(@Param("userId") Long userId, @Param("status") String status);

    String findStatusAccountById(Long id);

    // 주소 업데이트
    void updateUserAddress(User user);

    // 구독 시작. 이미 구독 중이면 0
    int startPlan(@Param("id") Long id, @Param("planId") Long planId);

    boolean hasActivePlan(Long id);

    // 연락처 업데이트
    void updateUserPhoneNum(User user);

    // 이번 주에 대여한 횟수로 rental_cnt 업데이트
    void resetRentalCnt();

    // 28일 이후 plan 업데이트
    void resetPlan();

    int updatePassword(@Param("id") Long id, @Param("password") String password);
}
