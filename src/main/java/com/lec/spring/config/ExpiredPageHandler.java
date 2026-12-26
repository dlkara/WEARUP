package com.lec.spring.config;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandlerImpl;
import org.springframework.security.web.csrf.CsrfException;

import java.io.IOException;

// - 화면을 오래 열어 두어 토큰이 만료된 경우 새 화면을 받아 다시 시도하게 안내
class ExpiredPageHandler extends AccessDeniedHandlerImpl {
    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException exception) throws IOException, ServletException {
        if (exception instanceof CsrfException) {
            AlertPage.write(request, response, HttpStatus.FORBIDDEN, "화면이 만료되었습니다. 다시 시도해주세요.",
                    "location.replace(document.referrer.startsWith(location.origin + '/') ? document.referrer : '/login');");
            return;
        }
        super.handle(request, response, exception);
    }
}
