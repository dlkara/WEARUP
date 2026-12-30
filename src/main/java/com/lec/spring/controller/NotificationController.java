package com.lec.spring.controller;

import com.lec.spring.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@RequiredArgsConstructor
public class NotificationController {
    private final NotificationService notificationService;

    @GetMapping("/notifications")
    public String list(Model model) {
        model.addAttribute("notifications", notificationService.openMine());
        return "notification/list";
    }
}
