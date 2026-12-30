package com.lec.spring.config.oauth;

import com.lec.spring.domain.User;
import com.lec.spring.security.UsernamePolicy;
import com.lec.spring.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SocialLoginTest {
    private final UserService users = mock(UserService.class);
    private final UsernamePolicy policy = mock(UsernamePolicy.class);
    private final PrincipalOauth2UserService service = new PrincipalOauth2UserService(users, policy);
    private final Map<String, Object> kakao = Map.of("id", 777L, "properties", Map.of("nickname", "길동"));

    private void rejected(String provider, Map<String, Object> attributes) {
        assertThatThrownBy(() -> service.login(provider, attributes))
                .isInstanceOfSatisfying(OAuth2AuthenticationException.class,
                        ex -> assertThat(ex.getError().getErrorCode()).isEqualTo(PrincipalOauth2UserService.ACCOUNT_REJECTED));
        verify(users, never()).registerSocial(any());
    }

    @Test void linkedAccountLogsInWithoutRegistration() {
        User stored = User.builder().id(5L).username("kakao_777").statusAccount("ACTIVE").build();
        when(users.findBySocialAccount("kakao", "777")).thenReturn(stored);
        assertThat(service.login("kakao", kakao).getUser()).isSameAs(stored);
        verify(users, never()).registerSocial(any());
    }

    @Test void deletedAccountIsRejected() {
        when(users.findBySocialAccount("kakao", "777"))
                .thenReturn(User.builder().id(5L).statusAccount("DELETED").build());
        rejected("kakao", kakao);
    }

    @Test void unlinkedAccountWithSameUsernameIsNotTakenOver() {
        when(policy.isTaken("kakao_777")).thenReturn(true);
        rejected("kakao", kakao);
    }

    @Test void missingProviderIdIsRejected() {
        rejected("kakao", new HashMap<>());
        rejected("naver", Map.of("response", new HashMap<>()));
    }
}
