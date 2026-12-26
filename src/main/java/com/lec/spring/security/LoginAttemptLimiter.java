package com.lec.spring.security;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * - 로그인 실패를 아이디+IP와 IP 단위로 세어 비밀번호 대입 차단
 * - 아이디만으로 잠그면 남이 내 계정을 잠글 수 있어 IP와 함께 계산
 * - 서버 메모리에 저장하므로 재시작하면 초기화되고 서버 여러 대가 공유하지 않음
 */
@Component
public class LoginAttemptLimiter {
    public static final int MAX_PER_ACCOUNT = 5;
    public static final int MAX_PER_IP = 50;
    public static final Duration WINDOW = Duration.ofMinutes(10);
    private static final int CLEANUP_SIZE = 10_000;
    private static final int MAX_USERNAME = 100;

    private record Attempts(int count, long expiresAt) { }

    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();
    private final Clock clock;

    public LoginAttemptLimiter() { this(Clock.systemUTC()); }
    LoginAttemptLimiter(Clock clock) { this.clock = clock; }

    // - 동시에 여러 번 보내도 한도를 넘지 못하도록 비밀번호를 확인하기 전에 먼저 셈
    public boolean tryAcquire(String username, String ip) {
        long now = clock.millis();
        if (attempts.size() > CLEANUP_SIZE) attempts.values().removeIf(a -> a.expiresAt() <= now);
        return increase(ip, now) <= MAX_PER_IP && increase(accountKey(username, ip), now) <= MAX_PER_ACCOUNT;
    }

    // - 로그인에 성공하면 방금 센 횟수를 되돌림
    public void succeeded(String username, String ip) {
        attempts.remove(accountKey(username, ip));
        attempts.computeIfPresent(ip, (key, a) -> a.count() <= 1 ? null : new Attempts(a.count() - 1, a.expiresAt()));
    }

    private int increase(String key, long now) {
        return attempts.compute(key, (k, a) -> a == null || a.expiresAt() <= now
                ? new Attempts(1, now + WINDOW.toMillis())
                : new Attempts(Math.min(a.count() + 1, MAX_PER_IP + 1), a.expiresAt())).count();
    }

    private static String accountKey(String username, String ip) {
        String name = username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
        return ip + "|" + name.substring(0, Math.min(name.length(), MAX_USERNAME));
    }
}
