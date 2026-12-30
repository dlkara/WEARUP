package com.lec.spring.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

import java.security.Principal;

@Controller
public class HomeController {
	
	// - 첫 화면은 로그인 전이면 로그인 페이지, 로그인 후면 피드
	@RequestMapping("/")
	public String root(Principal principal) {
		return principal == null ? "redirect:/login" : "redirect:/post/list";
	}
	
	// "/home" 요청이 들어오면 /post/list 로 리다이렉트
	@RequestMapping("/home")
	public String home() {
		return "redirect:/post/list";
	}
	
}
