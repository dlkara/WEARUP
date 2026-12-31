package com.lec.spring.repository;

import com.lec.spring.domain.Notification;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface NotificationRepository {
    // dedupeKey가 같은 알림이 이미 있으면 저장하지 않음
    int save(Notification notification);

    // userId와 brandId 중 하나만 지정
    List<Notification> findRecent(@Param("userId") Long userId, @Param("brandId") Long brandId);

    int countUnread(@Param("userId") Long userId, @Param("brandId") Long brandId);

    int markRead(@Param("userId") Long userId, @Param("brandId") Long brandId, @Param("lastId") Long lastId);

    // 반납일이 하루 안으로 남은 대여
    int saveDueSoon();

    int saveOverdue();

    int deleteOld();
}
