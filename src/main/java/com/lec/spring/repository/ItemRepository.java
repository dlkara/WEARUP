package com.lec.spring.repository;

import com.lec.spring.domain.Item;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ItemRepository {

    // 상품 리스트 조회
    List<Item> findByBrandId(Long brandId);

    // 상품 등록
    int save(Item item);

    // 상품 상세 조회
    Item findById(Long id);

    // 상품 목록 한 페이지 조회. category와 keyword가 null이면 해당 조건 제외
    List<Item> findPage(@Param("category") String category, @Param("keyword") String keyword, @Param("limit") int limit, @Param("offset") int offset);

    // 대여 가능한 상품을 대여 중으로 변경
    int claim(Long id);

    // 상품 행을 잠가 같은 상품의 대여·반납을 한 번에 하나만 처리
    Long lockById(Long id);

    // 상품 정보 수정
    int update(Item item);

    // 상품 존재하지 않는 것으로 표시 (is_exist = false)
    int markAsNotExist(Long id);

    // 해당 브랜드가 등록한 모든 상품을 존재하지 않음 처리
    // 특정 브랜드가 탈퇴하면 모든 상품 is_exist false 처리
    int markAllItemsAsNotExistByBrandId(Long brandId);

    // 반납 후 대여 가능 상태로 되돌림. 브랜드가 중지한 상품은 대여 불가로 남음
    void reopen(@Param("itemId") Long itemId);

    // 반납되지 않은 대여가 있는지
    boolean isRented(Long id);


    // 대여 시작 시 대여 중으로 표시 (중지 상태와 무관)
    int markRented(Long id);

    // 예약 판정용 원래 플래그 (is_available, is_paused, is_exist)
    Item findFlags(Long id);
}
