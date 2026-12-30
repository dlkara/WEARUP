package com.lec.spring.config.oauth;

import com.lec.spring.config.PrincipalUserDetails;
import com.lec.spring.config.oauth.provider.GoogleUserInfo;
import com.lec.spring.config.oauth.provider.KakaoUserInfo;
import com.lec.spring.config.oauth.provider.NaverUserInfo;
import com.lec.spring.config.oauth.provider.OAuth2UserInfo;
import com.lec.spring.domain.User;
import com.lec.spring.security.UsernamePolicy;
import com.lec.spring.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * OAuth2UserService<OAuth2UserRequest, OAuth2User>(I)
 * └─ DefaultOAuth2UserService
 */
// - 소셜 로그인을 끄면 공급자 키도 요구하지 않음
@Slf4j
@Service
@ConditionalOnProperty(name = "app.oauth2.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
public class PrincipalOauth2UserService extends DefaultOAuth2UserService {

    // - 화면에 보여도 되는 거부 사유를 구분하는 오류 코드
    public static final String ACCOUNT_REJECTED = "account_rejected";

    private final UserService userService;
    private final UsernamePolicy usernamePolicy;

    // - 외부 제공자의 인증이 끝나면 자동으로 호출
    @Override
    public OAuth2User loadUser(OAuth2UserRequest userRequest) throws OAuth2AuthenticationException {
        OAuth2User oAuth2User = super.loadUser(userRequest);
        String provider = userRequest.getClientRegistration().getRegistrationId();
        return login(provider, oAuth2User.getAttributes());
    }

    /**
     * - 회원은 아이디가 아니라 provider + provider_id로 찾음
     * - 같은 아이디의 연결되지 않은 계정이 있으면 자동으로 연결하지 않고 거부
     */
    PrincipalUserDetails login(String provider, Map<String, Object> attributes) {
        // 플랫폼마다 제공하는 데이터 형식이 다르기 때문에 분기 처리
        OAuth2UserInfo info = switch (provider) {
            case "google" -> new GoogleUserInfo(attributes);
            case "naver" -> new NaverUserInfo(attributes);
            case "kakao" -> new KakaoUserInfo(attributes);
            default -> throw rejected("지원하지 않는 소셜 로그인입니다.");
        };
        String providerId = info.getProviderId();
        // - KakaoUserInfo는 id가 없으면 문자열 "null"을 반환
        if (providerId == null || providerId.isBlank() || "null".equals(providerId)) {
            throw rejected("소셜 계정 정보를 확인할 수 없습니다.");
        }

        User user = userService.findBySocialAccount(provider, providerId);
        if (user == null) {
            String username = provider + "_" + providerId;
            if (usernamePolicy.isTaken(username)) {
                log.warn("event=SOCIAL_LOGIN_REJECTED provider={} reasonCode=UNLINKED_USERNAME_EXISTS", provider);
                throw rejected("이 소셜 계정은 기존 계정과 연결이 필요합니다. 관리자에게 문의해 주세요.");
            }
            user = userService.registerSocial(User.builder()
                    .username(username)
                    .name(info.getName())
                    .email(info.getEmail())
                    .provider(provider)
                    .providerId(providerId)
                    .build());
        }
        if ("DELETED".equals(user.getStatusAccount())) {
            throw rejected("탈퇴한 계정입니다.");
        }

        PrincipalUserDetails principal = new PrincipalUserDetails(user, attributes);
        principal.setUserService(userService);
        return principal;
    }

    private static OAuth2AuthenticationException rejected(String message) {
        return new OAuth2AuthenticationException(new OAuth2Error(ACCOUNT_REJECTED, message, null), message);
    }
}
