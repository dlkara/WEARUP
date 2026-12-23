package com.lec.spring.domain;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.*;

import java.time.LocalDateTime;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class User {
	
	private Long id;
	private Long authId;
	private Long planId;
	
	private String username;
	@JsonIgnore // Json 으로 변환될 때 무시
	private String password;
	@ToString.Exclude   // toString() 메소드 생성 시 제외
	@JsonIgnore
	private String rePassword;
	
	private String name;
	private String phoneNum;
	private String email;
	private String zipcode;
	private String address;
	private String addressDetail;
	private Integer point;
	
	private String provider;
	private String providerId;
	private String statusPlan;
	
	@JsonIgnore
	@JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
	private LocalDateTime signedAt;
	@JsonIgnore
	@JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
	private LocalDateTime paidAt;

	private String statusAccount;
	
	private Integer rentalCnt;

	private Plan plan;

	// - 소셜 계정은 일반 로그인과 비밀번호 변경 대상이 아님
	// - JSON 응답에 섞이지 않도록 getter 이름 규칙을 쓰지 않음
	public boolean hasSocialLogin() { return provider != null; }

	public Plan getPlan() { return plan; }
	public void setPlan(Plan plan) { this.plan = plan; }


}
