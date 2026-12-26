package com.lec.spring.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;

import java.io.IOException;

// - 필터와 핸들러에서 안내 문구를 띄우고 이동시키는 화면. 인자는 코드에 적힌 문자열만 사용
final class AlertPage {
    private AlertPage() { }

    static void write(HttpServletRequest request, HttpServletResponse response, HttpStatus status,
                      String message, String nextScript) throws IOException {
        response.setStatus(status.value());
        response.setContentType("text/html;charset=UTF-8");
        response.getWriter().write("""
                <!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><title>WEARUP</title></head><body>
                <script nonce="%s">alert("%s"); %s</script>
                </body></html>""".formatted(request.getAttribute(ContentSecurityPolicyFilter.NONCE), message, nextScript));
    }
}
