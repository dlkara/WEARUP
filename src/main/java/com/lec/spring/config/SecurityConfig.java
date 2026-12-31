package com.lec.spring.config;

import com.lec.spring.config.oauth.PrincipalOauth2UserService;
import com.lec.spring.domain.Brand;
import com.lec.spring.domain.User;
import com.lec.spring.security.LoginAttemptLimiter;
import jakarta.servlet.http.HttpSession;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.savedrequest.SavedRequest;
import org.springframework.security.web.session.HttpSessionEventPublisher;

@Configuration // 이 클래스는 설정용
@EnableWebSecurity // Spring Securirty 보안 기능 켬
@RequiredArgsConstructor //final 로 선언된 변수를 자동으로 생성자에서 넣어줌
public class SecurityConfig {

    //--------------------------------------------------------
    // OAuth 로그인

    // - 소셜 로그인을 끈 로컬 환경에서는 OAuth 서비스 빈을 조회하지 않음
    private final ObjectProvider<PrincipalOauth2UserService> oauth2UserService;
    private final ObjectProvider<CustomOAuth2SuccessHandler> oauth2SuccessHandler;

    @Value("${app.oauth2.enabled:true}")
    private boolean oauth2Enabled;

    private final LoginFailureHandler loginFailureHandler;
    private final LoginSuccessHandler loginSuccessHandler;
    private final LoginAttemptLimiter loginAttemptLimiter;


    //비밀번호 암호화
    @Bean
    public BCryptPasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public static SessionRegistry sessionRegistry() {
        return new SessionRegistryImpl();
    }

    // - 만료된 세션을 기록에서 제거
    @Bean
    public static HttpSessionEventPublisher httpSessionEventPublisher() {
        return new HttpSessionEventPublisher();
    }

    // - 계정 상태는 비밀번호를 확인한 뒤에 검사. 아이디만 아는 사람에게 탈퇴·승인 여부를 알리지 않음
    @Bean
    public DaoAuthenticationProvider authenticationProvider(PrincipalService principalService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(principalService);
        provider.setPasswordEncoder(passwordEncoder);
        provider.setPostAuthenticationChecks(account -> {
            String reason = account instanceof RejectableAccount rejectable ? rejectable.getRejectReason() : null;
            if (reason != null) throw new DisabledException(reason);
        });
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration config)
            throws Exception {
        return config.getAuthenticationManager();
    }
    // AuthenticationManager : 인증 처리 관리자. 로그인 시도 시 유효한 사용자인지, ID&PW 일치하는지 확인
    // AuthenticationConfiguration config : Spring Security가 내부적으로 가지고 있는 로그인 설정 정보들이 모여있음
    // 그 안에 이미 만들어진 AuthenticationManager가 들어있음 > 그걸 꺼내서 @Bean 으로 등록
    
    // 순환참조를 막기 위해 static(정적)으로 선언
    @Bean
    public static HttpSessionRequestCache httpSessionRequestCache() {
        return new HttpSessionRequestCache();
    }


    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http, SessionRegistry sessionRegistry) throws Exception {
        // SecurityFilterChanin을 반환: 보안 규칙이 담긴 상자를 만들어서 반환
        // HttpSecurity http: 보안 설정 도구. 어떤 페이지에 누가 들어올 수 있는지 설정
        http
                // - CSRF 보호는 기본값(켜짐) 사용. 폼은 th:action, JS 요청은 header.js가 토큰을 붙임
                .exceptionHandling(ex -> ex.accessDeniedHandler(new ExpiredPageHandler()))
                .addFilterBefore(new LoginAttemptFilter(loginAttemptLimiter, loginFailureHandler),
                        UsernamePasswordAuthenticationFilter.class)
                // - 로그인 수는 제한하지 않고, 비밀번호 재설정 때 로그인된 세션을 끝내기 위해 기록만 함
                .sessionManagement(session -> session.maximumSessions(-1)
                        .sessionRegistry(sessionRegistry).expiredUrl("/login?expired"))
                .authorizeHttpRequests(auth->auth
                        // - 첨부 변경 경로를 먼저 보호하고 상품 조회만 공개
                        .requestMatchers("/item/attachment/**").hasAuthority("BRAND")
                        .requestMatchers(HttpMethod.GET, "/item/**").permitAll()
                        // - 댓글은 조회만 공개하고 작성·삭제는 로그인 필요
                        .requestMatchers(HttpMethod.GET, "/comment/list/**").permitAll()
                        // 누구나 접근 가능
                        .requestMatchers(
                                "/", "/error", "/actuator/health",
                                "/login", "/register/**", "/password/**",
                                "/css/**", "/js/**", "/images/**", "/upload/**", "/common/**",
                                "/post/list", "/post/detail/**",
                                
                                // DevTools PWA 메타파일 경로
                                "/.well-known/**", "/appspecific/**"
                        ).permitAll()
                        
                        // 특정 권한을 가진 계정만 접근 가능
                        .requestMatchers("/brand/**").hasAuthority("BRAND")
                        .requestMatchers("/admin/**").hasAuthority("ADMIN")
                        .requestMatchers("/user/withdraw").authenticated()
                        
                        // 그 외 모든 주소는 로그인한 사람만 접근 가능
                        .anyRequest().authenticated()
                )   // authorizeHttpRequests

                
                .formLogin(form->form // 로그인화면을 어떻게 보여줄지
                        .loginPage("/login") // 로그인 페이지 설정
                        .loginProcessingUrl("/login") // 아이디 비번 입력하고 로그인 버튼 누르면 /login 으로 전송
                                                      // 근데 이때 Spring Security가 이 요청을 가로채서 로그인 처리 자동으로 해줌
                                                      // 권한별 리다이렉트 핸들러
                        // 로그인 실패 시 처리할 핸들러
                        .failureHandler(loginFailureHandler)
                        // 로그인 성공 시 처리할 핸들러
                        .successHandler(loginSuccessHandler)
                        // 위에서 설정한 로그인 관련 URL 들은 로그인 안해도 누구나 접근 가능
                        .permitAll()
                        
                ) // formLogin


                .logout(logout -> logout
                        .logoutUrl("/logout")
                        .logoutSuccessUrl("/login?logout")
                        .permitAll() // 로그아웃 페이지도 아무나 다 볼수있게~
                ); // logout

        // - 기본값은 기존 OAuth 로그인 유지, local 설정에서만 비활성화
        if (oauth2Enabled) {
            http.oauth2Login(oauth -> oauth
                    .loginPage("/login")
                    .userInfoEndpoint(userInfo -> userInfo.userService(oauth2UserService.getObject()))
                    .successHandler(oauth2SuccessHandler.getObject())
                    .failureHandler(loginFailureHandler));
        }

        return http.build(); // 지금까지 설정한 모든 보안 규칙을 하나로 묶어 스프링에 넘겨줌

    }//SecurityFilterChain

} // SecurityConfig
