package com.lec.spring.repository;

import org.apache.ibatis.annotations.*;

import java.util.Map;

@Mapper
public interface PasswordResetRepository {
    @Insert("INSERT INTO PasswordReset (user_id, brand_id, token_hash) VALUES (#{userId}, #{brandId}, #{hash})")
    int save(@Param("userId") Long userId, @Param("brandId") Long brandId, @Param("hash") String hash);

    @Select("SELECT COUNT(*) FROM PasswordReset WHERE (user_id = #{userId} OR brand_id = #{brandId}) AND created_at > NOW() - INTERVAL 1 HOUR")
    int countLastHour(@Param("userId") Long userId, @Param("brandId") Long brandId);

    // 10분 안에 만든 요청만 유효. 같은 링크를 동시에 써도 한 번만 통과하도록 잠금
    @Select("SELECT user_id AS userId, brand_id AS brandId FROM PasswordReset WHERE token_hash = #{hash} AND created_at > NOW() - INTERVAL 10 MINUTE FOR UPDATE")
    Map<String, Object> lockValid(String hash);

    @Delete("DELETE FROM PasswordReset WHERE user_id = #{userId} OR brand_id = #{brandId}")
    int deleteAll(@Param("userId") Long userId, @Param("brandId") Long brandId);

    @Delete("DELETE FROM PasswordReset WHERE created_at < NOW() - INTERVAL 1 DAY")
    int deleteOld();
}
