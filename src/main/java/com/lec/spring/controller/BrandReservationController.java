package com.lec.spring.controller;

import com.lec.spring.domain.Reservation;
import com.lec.spring.security.ResourceAccess;
import com.lec.spring.service.ReservationService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;

@Controller
@RequestMapping("/brand/reservation")
public class BrandReservationController {

    private final ReservationService reservationService;
    private final ResourceAccess resourceAccess;

    public BrandReservationController(ReservationService reservationService, ResourceAccess resourceAccess) {
        this.reservationService = reservationService;
        this.resourceAccess = resourceAccess;
    }

    // 브랜드 상품에 들어온 확정 예약 목록 (시작일 순). 배송 준비용
    @GetMapping("/list")
    public String list(Model model) {
        Long brandId = resourceAccess.requireBrandId();
        List<Reservation> reservations = reservationService.findUpcomingOfBrand(brandId);
        model.addAttribute("reservations", reservations);
        return "brand/reservation/list";
    }
}
