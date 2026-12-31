package com.lec.spring.controller;

import com.lec.spring.security.PasswordPolicy;
import com.lec.spring.service.PasswordResetService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
@RequestMapping("/password")
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.password-reset.enabled", havingValue = "true")
public class PasswordResetController {
    private final PasswordResetService passwordResetService;

    @GetMapping("/forgot")
    public String forgot() { return "password/forgot"; }

    @PostMapping("/forgot")
    public String send(@RequestParam String username, @RequestParam String email, HttpServletRequest request, Model model) {
        boolean accepted = passwordResetService.request(username, email, request.getRemoteAddr());
        model.addAttribute(accepted ? "success" : "error", accepted
                ? "입력한 정보와 일치하는 계정이 있으면 재설정 메일을 보냈습니다. 메일함을 확인해 주세요."
                : "요청이 너무 많습니다. 10분 뒤에 다시 시도해 주세요.");
        return "password/forgot";
    }

    // - 링크의 값이 외부 사이트로 전달되지 않도록 Referer를 보내지 않음
    @GetMapping("/reset")
    public String form(@RequestParam(defaultValue = "") String token, HttpServletResponse response, Model model) {
        response.setHeader("Referrer-Policy", "no-referrer");
        model.addAttribute("token", token);
        return "password/reset";
    }

    @PostMapping("/reset")
    public String reset(@RequestParam String token, @RequestParam String password, @RequestParam String rePassword, Model model) {
        String error = PasswordPolicy.rejectReason(password);
        if (error == null && !password.equals(rePassword)) error = "비밀번호가 일치하지 않습니다.";
        if (error == null && !passwordResetService.reset(token, password)) error = "링크가 만료되었거나 이미 사용되었습니다. 비밀번호 찾기를 다시 해 주세요.";
        if (error == null) return "redirect:/login?reset";
        model.addAttribute("token", token);
        model.addAttribute("error", error);
        return "password/reset";
    }
}
