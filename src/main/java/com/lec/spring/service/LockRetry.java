package com.lec.spring.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.PessimisticLockingFailureException;

import java.util.function.Supplier;

/**
 * - 교착 상태(데드락)나 잠금 대기 초과로 실패한 트랜잭션을 처음부터 다시 실행
 * - 재시도는 트랜잭션 전체 단위. 한 문장만 다시 보내면 앞의 잠금과 판정이 어긋남
 */
@Slf4j
public final class LockRetry {

    private static final int MAX_RETRIES = 2;

    private LockRetry() { }

    public static void run(Runnable transaction) {
        run(() -> {
            transaction.run();
            return null;
        });
    }

    public static <T> T run(Supplier<T> transaction) {
        for (int attempt = 0; ; attempt++) {
            try {
                return transaction.get();
            } catch (PessimisticLockingFailureException e) {
                if (attempt >= MAX_RETRIES) throw e;
                log.warn("event=TX_LOCK_RETRY attempt={} reasonCode=PESSIMISTIC_LOCK_FAILED", attempt + 1);
            }
        }
    }
}
