package com.lec.spring.config;

import com.lec.spring.security.LoginAttemptLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

// - SecurityConfig에서 로그인 처리 바로 앞에만 등록하므로 @Component를 붙이지 않음
@Slf4j
@RequiredArgsConstructor
class LoginAttemptFilter extends OncePerRequestFilter {
    private final LoginAttemptLimiter limiter;
    private final AuthenticationFailureHandler failureHandler;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        boolean login = "POST".equals(request.getMethod())
                && request.getRequestURI().equals(request.getContextPath() + "/login");
        if (login && !limiter.tryAcquire(request.getParameter("username"), request.getRemoteAddr())) {
            log.warn("event=LOGIN_BLOCKED reasonCode=TOO_MANY_ATTEMPTS");
            failureHandler.onAuthenticationFailure(request, response, new LockedException("TOO_MANY_ATTEMPTS"));
            return;
        }
        chain.doFilter(request, response);
    }
}
