package com.lec.spring.phase6;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@TestPropertySource(properties = {"app.password-reset.enabled=true", "app.base-url=https://wearup.test", "app.password-reset.from=no-reply@wearup.test"})
class PasswordResetTest extends Phase6Test {
    @MockitoBean JavaMailSender mailSender;

    private String forgot(String username, String email, String ip) throws Exception {
        return mvc.perform(post("/password/forgot").with(csrf()).with(r -> { r.setRemoteAddr(ip); r.addHeader("Host", "evil.test"); return r; })
                .param("username", username).param("email", email)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()
                .replaceAll("name=\"_csrf\"[^>]*|nonce=\"[^\"]*\"", "");
    }
    private String ip() { return "10.7." + new Random().nextInt(250) + "." + new Random().nextInt(250); }
    private String mailedToken(String to) {
        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, timeout(5000)).send(mail.capture());
        assertThat(mail.getValue().getTo()).containsExactly(to);
        assertThat(mail.getValue().getText()).contains("https://wearup.test/password/reset?token=").doesNotContain("evil.test");
        clearInvocations(mailSender);
        return mail.getValue().getText().split("token=")[1].split("\\s")[0];
    }
    private ResultActions reset(String token, String password, String again) throws Exception {
        return mvc.perform(post("/password/reset").with(csrf()).param("token", token).param("password", password).param("rePassword", again));
    }

    @Test void memberResetsOnceAndIsLoggedOutEverywhere() throws Exception {
        MockHttpSession alice = login("alice"), bob = login("bob");
        forgot("alice", "ALICE@example.com", ip());
        String token = mailedToken("alice@example.com");
        assertThat(text("SELECT token_hash FROM PasswordReset")).hasSize(64).isNotEqualTo(token);
        mvc.perform(get("/password/reset").param("token", token)).andExpect(header().string("Referrer-Policy", "no-referrer")).andExpect(content().string(containsString(token)));
        reset(token, "short", "short").andExpect(content().string(containsString("8자 이상")));
        reset(token, "new-password", "different").andExpect(content().string(containsString("일치하지 않습니다")));
        reset(token, "new-password", "new-password").andExpect(redirectedUrl("/login?reset"));
        reset(token, "again-password", "again-password").andExpect(content().string(containsString("만료되었거나 이미 사용")));
        assertThat(loginUrl("alice", "pw")).contains("error");
        assertThat(loginUrl("alice", "new-password")).doesNotContain("error");
        mvc.perform(get("/user/mypage/detail").session(alice)).andExpect(redirectedUrl("/login?expired"));
        mvc.perform(get("/user/mypage/detail").session(bob)).andExpect(status().isOk());
    }

    @Test void linkStillWorksAfterNineMinutes() throws Exception {
        forgot("alice", "alice@example.com", ip());
        String token = mailedToken("alice@example.com");
        db.update("UPDATE PasswordReset SET created_at=NOW()-INTERVAL 9 MINUTE");
        reset(token, "new-password", "new-password").andExpect(redirectedUrl("/login?reset"));
    }

    @Test void brandCanResetToo() throws Exception {
        db.update("UPDATE Brand SET email='brand@example.com' WHERE id=1");
        forgot("brand1", "brand@example.com", ip());
        reset(mailedToken("brand@example.com"), "new-password", "new-password").andExpect(redirectedUrl("/login?reset"));
        assertThat(loginUrl("brand1", "new-password")).isEqualTo("/brand/list");
    }

    @Test void unknownAccountsLookTheSameAndGetNoMail() throws Exception {
        db.update("UPDATE User SET provider='kakao', provider_id='7' WHERE id=3");
        String expected = forgot("nobody", "alice@example.com", ip());
        assertThat(expected).contains("일치하는 계정이 있으면");
        assertThat(forgot("alice", "wrong@example.com", ip())).isEqualTo(expected);
        assertThat(forgot("bob", "bob@example.com", ip())).isEqualTo(expected);
        assertThat(forgot("brand1", "", ip())).isEqualTo(expected);
        verify(mailSender, after(700).never()).send(isA(SimpleMailMessage.class));
        assertThat(num("SELECT COUNT(*) FROM PasswordReset")).isZero();
    }

    @Test void expiredLinkAndTooManyRequestsAreRejected() throws Exception {
        forgot("alice", "alice@example.com", ip());
        String token = mailedToken("alice@example.com");
        db.update("UPDATE PasswordReset SET created_at=NOW()-INTERVAL 11 MINUTE");
        reset(token, "new-password", "new-password").andExpect(content().string(containsString("만료되었거나")));
        db.update("INSERT INTO PasswordReset(user_id, token_hash) VALUES (2,'a'),(2,'b')");
        forgot("alice", "alice@example.com", ip());
        verify(mailSender, after(700).never()).send(isA(SimpleMailMessage.class));
        String ip = ip();
        for (int i = 0; i < 5; i++) forgot("nobody", "x@example.com", ip);
        assertThat(forgot("nobody", "x@example.com", ip)).contains("요청이 너무 많습니다");
    }

    @Test void changingEmailNeedsCurrentPassword() throws Exception {
        MockHttpSession alice = login("alice"), brand = login("brand1");
        var form = post("/user/mypage/update").with(csrf()).session(alice).param("name", "앨리스").param("email", "thief@example.com");
        mvc.perform(form).andExpect(content().string(containsString("이메일을 바꾸려면 현재 비밀번호")));
        assertThat(text("SELECT email FROM User WHERE id=2")).isEqualTo("alice@example.com");
        mvc.perform(post("/user/mypage/update").with(csrf()).session(alice).param("name", "앨리스").param("email", "alice@company.co.kr").param("currentPassword", "pw"))
                .andExpect(redirectedUrl("/user/mypage/detail"));
        assertThat(text("SELECT email FROM User WHERE id=2")).isEqualTo("alice@company.co.kr");

        mvc.perform(multipart("/brand/mypage/update").with(csrf()).session(brand).param("phoneNum", "02").param("email", "thief@example.com")).andExpect(redirectedUrl("/brand/mypage/update"));
        assertThat(num("SELECT COUNT(*) FROM Brand WHERE email IS NOT NULL")).isZero();
        mvc.perform(multipart("/brand/mypage/update").with(csrf()).session(brand).param("phoneNum", "02").param("email", "b@example.com").param("currentPassword", "pw")).andExpect(status().isOk());
        assertThat(text("SELECT email FROM Brand WHERE id=1")).isEqualTo("b@example.com");
    }
}
