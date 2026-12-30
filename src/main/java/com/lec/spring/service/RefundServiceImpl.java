package com.lec.spring.service;

import com.lec.spring.domain.RefundForm;
import com.lec.spring.domain.RefundRequest;
import com.lec.spring.repository.RefundRepository;
import com.lec.spring.repository.UserRepository;
import com.lec.spring.security.MutationLog;
import com.lec.spring.security.ResourceAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
@RequiredArgsConstructor
public class RefundServiceImpl implements RefundService {
    private final RefundRepository refundRepository;
    private final UserRepository userRepository;
    private final ResourceAccess resourceAccess;

    @Override
    @Transactional
    public void request(Long userId, RefundForm form) {
        // - 잔액 확인과 차감을 한 번에 처리하고, 차감에 성공했을 때만 신청 저장
        if (userRepository.refundPoint(userId, form.getAmount()) == 0) {
            throw new IllegalArgumentException("포인트가 부족합니다.");
        }
        RefundRequest refund = new RefundRequest();
        refund.setUserId(userId);
        refund.setAmount(form.getAmount());
        refund.setBankName(form.getBankName().trim());
        refund.setHolder(form.getHolder().trim());
        refund.setAccountNumber(form.getAccountNumber());
        refundRepository.save(refund);
        MutationLog.success("REQUEST", "REFUND", refund.getId(), userId);
    }

    @Override
    public List<RefundRequest> findByUserId(Long userId) {
        return refundRepository.findByUserId(userId);
    }

    @Override
    public List<RefundRequest> findRecent() {
        return refundRepository.findRecent();
    }

    @Override
    @Transactional
    public void complete(Long id) {
        process(id, "COMPLETED");
    }

    @Override
    @Transactional
    public void reject(Long id) {
        RefundRequest refund = process(id, "REJECTED");
        userRepository.addPoint(refund.getUserId(), refund.getAmount());
    }

    private RefundRequest process(Long id, String status) {
        // - 두 번 눌러도 포인트가 두 번 반환되지 않도록 처리 전 상태에서만 변경
        if (refundRepository.process(id, status) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "REFUND_ALREADY_PROCESSED");
        }
        MutationLog.success(status, "REFUND", id, resourceAccess.requireUserId());
        return refundRepository.findById(id);
    }
}
