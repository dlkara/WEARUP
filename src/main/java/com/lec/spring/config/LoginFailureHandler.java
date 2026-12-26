package com.lec.spring.config;

import org.springframework.security.authentication.LockedException;
import com.lec.spring.config.oauth.PrincipalOauth2UserService;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URLEncoder;

@Component
public class LoginFailureHandler extends SimpleUrlAuthenticationFailureHandler {
	
	@Override
	public void onAuthenticationFailure(
			HttpServletRequest request,
			HttpServletResponse response,
			AuthenticationException exception
	) throws IOException, ServletException {
		// 기본 에러 메시지
		String errorMsg = "아이디나 비밀번호가 틀렸습니다.";
		
		// 직접 DisabledException 이거나, 내부에 감싸인 경우 모두 잡아낸다
		Throwable cause = exception;
		if (exception instanceof DisabledException
				|| (exception instanceof InternalAuthenticationServiceException
				&& exception.getCause() instanceof DisabledException)) {
			// 메시지는 loadUserByUsername()에서 던진 메시지를 그대로 사용
			DisabledException de = exception instanceof DisabledException
					? (DisabledException) exception
					: (DisabledException) exception.getCause();
			errorMsg = de.getMessage();
		} else if (exception instanceof LockedException) {
			errorMsg = "로그인 시도가 너무 많습니다. 10분 뒤에 다시 시도해주세요.";
		} else if (exception instanceof OAuth2AuthenticationException oauth) {
			// - 우리가 만든 거부 사유만 표시하고 외부 제공자의 오류 내용은 숨김
			errorMsg = PrincipalOauth2UserService.ACCOUNT_REJECTED.equals(oauth.getError().getErrorCode())
					? oauth.getMessage() : "소셜 로그인에 실패했습니다.";
		}
		
		// utf-8 로 인코딩하여 파라미터로 전달
		String encoded = URLEncoder.encode(errorMsg, "UTF-8");
		// 실패 리다이렉트 URL : /login?error=true&message=인코딩된메시지
		// - 핸들러는 모든 요청이 공유하므로 URL을 필드에 저장하지 않고 바로 이동
		getRedirectStrategy().sendRedirect(request, response, "/login?error=true&message=" + encoded);
	}
}
