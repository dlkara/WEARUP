package com.lec.spring.util;

import com.lec.spring.config.PrincipalUserDetails;
import com.lec.spring.domain.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public class U {
	
	// 현재 request 구하기
	public static HttpServletRequest getRequest() {
		ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
		return attrs.getRequest();
	}
	
	// 현재 session 구하기
	public static HttpSession getSession() {
		return getRequest().getSession();
	}
	
	// 현재 로그인한 사용자 User 구하기
	public static User getLoggedUser() {
		// 현재 로그인한 사용자
		// - SecurityContext에서 현재 인증 주체 조회
		PrincipalUserDetails principalUserDetails = (PrincipalUserDetails) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
		User user = principalUserDetails.getUser();
		return user;
	}
}
