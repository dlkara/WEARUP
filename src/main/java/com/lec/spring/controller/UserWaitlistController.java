package com.lec.spring.controller;

import com.lec.spring.security.ResourceAccess;
import com.lec.spring.service.RentalRejectedException;
import com.lec.spring.service.WaitlistService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDate;

// - 대기 신청과 차례에 대한 회원 행동 (수락·거절·대기 취소). 브랜드 계정은 requireUserId에서 403
@Controller
@RequestMapping("/user")
@RequiredArgsConstructor
public class UserWaitlistController {

    private final WaitlistService waitlistService;
    private final ResourceAccess resourceAccess;

    @PostMapping("/waitlist")
    public String join(@RequestParam Long itemId,
                       @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
                       RedirectAttributes redirectAttributes) {
        Long userId = resourceAccess.requireUserId();
        try {
            waitlistService.join(userId, itemId, startDate);
            redirectAttributes.addFlashAttribute("msg", "대기를 신청했습니다. 차례가 오면 알려 드립니다.");
        } catch (RentalRejectedException e) {
            redirectAttributes.addFlashAttribute("rentalError", e.getMessage());
        }
        return "redirect:/item/detail/" + itemId;
    }

    @PostMapping("/waitlist/{id}/cancel")
    public String cancelWaiting(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            waitlistService.cancelWaiting(id);
            redirectAttributes.addFlashAttribute("msg", "대기를 취소했습니다.");
        } catch (RentalRejectedException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/user/reservations";
    }

    @PostMapping("/reservations/{id}/accept")
    public String accept(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            waitlistService.accept(id);
            redirectAttributes.addFlashAttribute("msg", "예약을 확정했습니다. 배송을 준비해 드립니다.");
        } catch (RentalRejectedException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/user/reservations";
    }

    @PostMapping("/reservations/{id}/decline")
    public String decline(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            waitlistService.decline(id);
            redirectAttributes.addFlashAttribute("msg", "차례를 거절했습니다.");
        } catch (RentalRejectedException e) {
            redirectAttributes.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/user/reservations";
    }
}
