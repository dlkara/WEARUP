package com.lec.spring.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * - 업로드 한도를 넘으면 폼의 CSRF 토큰도 읽을 수 없어 403으로 보이므로
 *   Spring Security보다 먼저 확인하고 이유를 안내
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class UploadLimitFilter extends OncePerRequestFilter {
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String type = request.getContentType();
        return type == null || !type.toLowerCase().startsWith("multipart/form-data");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        try {
            request.getParts();
        } catch (IllegalStateException ex) {
            log.warn("event=UPLOAD_REJECTED reasonCode=SIZE_LIMIT_EXCEEDED");
            // - 이전 화면으로 돌아가 입력하던 내용을 유지
            AlertPage.write(request, response, HttpStatus.CONTENT_TOO_LARGE,
                    "이미지는 한 장에 5MB, 한 번에 모두 합해 20MB까지 올릴 수 있습니다.", "history.back();");
            return;
        }
        chain.doFilter(request, response);
    }
}
