package com.lec.spring.service;

import com.lec.spring.domain.Brand;
import com.lec.spring.domain.User;
import com.lec.spring.repository.BrandRepository;
import com.lec.spring.repository.PasswordResetRepository;
import com.lec.spring.repository.UserRepository;
import com.lec.spring.security.LoginAttemptLimiter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.task.TaskExecutor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;

/**
 * - 아이디와 이메일이 모두 맞을 때만 메일을 보내되, 화면에는 항상 같은 안내를 표시
 * - 링크는 30분 동안 한 번만 사용 가능
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.password-reset.enabled", havingValue = "true")
public class PasswordResetService {
    private static final int MAX_PER_HOUR = 3;

    private final UserRepository userRepository;
    private final BrandRepository brandRepository;
    private final PasswordResetRepository passwordResetRepository;
    private final PasswordEncoder passwordEncoder;
    private final JavaMailSender mailSender;
    private final TaskExecutor applicationTaskExecutor;
    private final SessionRegistry sessionRegistry;

    // - 메일의 링크 주소. 요청의 Host 헤더는 조작할 수 있어 사용하지 않음
    @Value("${app.base-url}")
    private String baseUrl;
    @Value("${app.password-reset.from}")
    private String from;

    private final LoginAttemptLimiter limiter = new LoginAttemptLimiter();
    private final SecureRandom random = new SecureRandom();

    // - 요청이 너무 많으면 false
    public boolean request(String username, String email, String ip) {
        if (!limiter.tryAcquire(username, ip)) return false;
        // - 계정이 있는지 응답 시간으로 알 수 없도록 조회와 발송을 모두 뒤에서 처리
        applicationTaskExecutor.execute(() -> {
            try {
                send(username, email);
            } catch (RuntimeException ex) {
                log.error("event=PASSWORD_RESET_MAIL_FAILED exceptionType={}", ex.getClass().getSimpleName());
            }
        });
        return true;
    }

    private void send(String username, String email) {
        if (username == null || email == null || email.isBlank()) return;
        User user = userRepository.findByUsername(username);
        Brand brand = user == null ? brandRepository.findByUsername(username) : null;
        String stored;
        if (user != null && !user.hasSocialLogin() && !"DELETED".equals(user.getStatusAccount())) stored = user.getEmail();
        else if (brand != null && Boolean.TRUE.equals(brand.getIsActived())) stored = brand.getEmail();
        else return;
        if (stored == null || !stored.strip().equalsIgnoreCase(email.strip())) return;

        Long userId = user == null ? null : user.getId();
        Long brandId = brand == null ? null : brand.getId();
        // - 남의 메일함에 메일을 계속 보내지 못하게 제한
        if (passwordResetRepository.countLastHour(userId, brandId) >= MAX_PER_HOUR) return;

        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        passwordResetRepository.save(userId, brandId, hash(token));

        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom(from);
        mail.setTo(stored.strip());
        mail.setSubject("[WearUp] 비밀번호 재설정 안내");
        mail.setText("아래 주소에서 새 비밀번호를 정해 주세요. 30분 동안 한 번만 사용할 수 있습니다.\n\n"
                + baseUrl + "/password/reset?token=" + token
                + "\n\n직접 요청하지 않았다면 이 메일을 무시해 주세요. 비밀번호는 바뀌지 않습니다.");
        mailSender.send(mail);
    }

    // - 링크가 만료되었거나 이미 사용했으면 false
    @Transactional
    public boolean reset(String token, String password) {
        Map<String, Object> target = token == null ? null : passwordResetRepository.lockValid(hash(token));
        if (target == null) return false;
        Long userId = id(target.get("userId"));
        Long brandId = id(target.get("brandId"));
        String username;
        if (userId != null) {
            userRepository.updatePassword(userId, passwordEncoder.encode(password));
            username = userRepository.findById(userId).getUsername();
        } else {
            brandRepository.updatePassword(brandId, passwordEncoder.encode(password));
            username = brandRepository.findById(brandId).getUsername();
        }
        passwordResetRepository.deleteAll(userId, brandId);
        logoutEverywhere(username);
        log.info("event=PASSWORD_RESET_COMPLETED userId={} brandId={}", userId, brandId);
        return true;
    }

    @Scheduled(cron = "0 40 4 * * *", zone = "Asia/Seoul")
    public void deleteOld() {
        passwordResetRepository.deleteOld();
    }

    // - 비밀번호를 알아낸 사람이 이미 로그인해 있을 수 있으므로 모든 기기에서 로그아웃
    private void logoutEverywhere(String username) {
        sessionRegistry.getAllPrincipals().stream()
                .filter(p -> p instanceof UserDetails details && details.getUsername().equals(username))
                .flatMap(p -> sessionRegistry.getAllSessions(p, false).stream())
                .forEach(SessionInformation::expireNow);
    }

    private static Long id(Object value) { return value == null ? null : ((Number) value).longValue(); }

    private static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
