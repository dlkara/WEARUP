package com.lec.spring.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * - 요청마다 만든 nonce가 붙은 스크립트와 우리 서버의 JS 파일만 실행 허용
 * - 템플릿에 스크립트를 추가할 때는 th:nonce="${cspNonce}"가 필요하고, onclick 같은 속성은 동작하지 않음
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class ContentSecurityPolicyFilter extends OncePerRequestFilter {
    static final String NONCE = "cspNonce";
    private static final String HEADER = "Content-Security-Policy";
    private static final String CDN = "https://cdn.jsdelivr.net https://cdnjs.cloudflare.com";
    // - t1.daumcdn.net: 주소 검색이 추가 스크립트를 직접 불러옴
    private static final String PAGE_POLICY = String.join("; ",
            "default-src 'self'",
            "script-src 'self' 'nonce-%s' https://t1.daumcdn.net",
            "style-src 'self' 'unsafe-inline' " + CDN,
            "font-src 'self' data: " + CDN,
            "img-src 'self' data: https:",
            // - 주소 검색 팝업은 이 페이지의 정책을 물려받고 안에서 카카오 화면을 띄움
            "frame-src postcode.map.kakao.com",
            "object-src 'none'",
            "base-uri 'none'",
            "form-action 'self'",
            "frame-ancestors 'none'");
    // - 업로드 폴더에 HTML·SVG가 남아 있어도 스크립트가 실행되지 않게 함
    private static final String UPLOAD_POLICY = "default-src 'none'; sandbox";

    private final SecureRandom random = new SecureRandom();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        byte[] bytes = new byte[16];
        random.nextBytes(bytes);
        String nonce = Base64.getEncoder().encodeToString(bytes);
        request.setAttribute(NONCE, nonce);
        boolean upload = request.getRequestURI().startsWith(request.getContextPath() + "/upload/");
        response.setHeader(HEADER, upload ? UPLOAD_POLICY : PAGE_POLICY.formatted(nonce));
        chain.doFilter(request, response);
    }
}
