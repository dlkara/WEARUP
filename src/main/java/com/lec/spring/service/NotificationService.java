package com.lec.spring.service;

import com.lec.spring.config.PrincipalBrandDetails;
import com.lec.spring.config.PrincipalUserDetails;
import com.lec.spring.domain.Notification;
import com.lec.spring.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class NotificationService {
    private final NotificationRepository notificationRepository;

    // - dedupeKey가 같으면 한 번만 저장. 매번 알려야 하면 null
    public void notifyUser(Long userId, String message, String link, String dedupeKey) {
        save(userId, null, message, link, dedupeKey);
    }

    public void notifyBrand(Long brandId, String message, String link, String dedupeKey) {
        save(null, brandId, message, link, dedupeKey);
    }

    // - 반납 임박과 연체 알림
    public void notifyReturns() {
        notificationRepository.saveDueSoon();
        notificationRepository.saveOverdue();
    }

    public void deleteOld() {
        notificationRepository.deleteOld();
    }

    // - 상단 메뉴에서 사용
    public int unreadCount() {
        Recipient me = me();
        return me == null ? 0 : notificationRepository.countUnread(me.userId(), me.brandId());
    }

    // - 목록을 열면 화면에 보인 알림까지만 읽음 처리
    public List<Notification> openMine() {
        Recipient me = me();
        if (me == null) return List.of();
        List<Notification> rows = notificationRepository.findRecent(me.userId(), me.brandId());
        if (!rows.isEmpty()) notificationRepository.markRead(me.userId(), me.brandId(), rows.get(0).getId());
        return rows;
    }

    private void save(Long userId, Long brandId, String message, String link, String dedupeKey) {
        Notification notification = new Notification();
        notification.setUserId(userId);
        notification.setBrandId(brandId);
        notification.setMessage(message);
        notification.setLink(link);
        notification.setDedupeKey(dedupeKey);
        notificationRepository.save(notification);
    }

    private record Recipient(Long userId, Long brandId) { }

    private static Recipient me() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        Object principal = authentication == null ? null : authentication.getPrincipal();
        if (principal instanceof PrincipalUserDetails user) return new Recipient(user.getUser().getId(), null);
        if (principal instanceof PrincipalBrandDetails brand) return new Recipient(null, brand.getBrand().getId());
        return null;
    }
}
