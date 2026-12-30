package com.lec.spring.controller;

import org.springframework.web.bind.annotation.RequestParam;
import com.lec.spring.domain.PageResult;
import com.lec.spring.domain.SearchKeyword;
import com.lec.spring.config.PrincipalUserDetails;
import com.lec.spring.domain.Item;
import com.lec.spring.domain.ItemAttachment;
import com.lec.spring.service.ItemAttachmentService;
import com.lec.spring.service.ItemService;
import com.lec.spring.service.UserService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;

@Controller
@RequestMapping("/item")
public class ItemController {

    private final ItemService itemService;
    private final ItemAttachmentService itemAttachmentService;
    private final UserService userService;

    public ItemController(ItemService itemService, ItemAttachmentService itemAttachmentService, UserService userService) {
        this.itemService = itemService;
        this.itemAttachmentService = itemAttachmentService;
        this.userService = userService;
    }

    // 전체 상품 목록 조회
    @GetMapping("/list")
    public String list(@RequestParam(defaultValue = "1") int page, @RequestParam(required = false) String q, Model model) {
        return showList(null, q, page, model);
    }

    // 카테고리 별 상품 목록 조회
    @GetMapping("/category/{category}")
    public String listByCategory(@PathVariable String category, @RequestParam(defaultValue = "1") int page,
                                 @RequestParam(required = false) String q, Model model) {
        return showList(category, q, page, model);
    }

    private String showList(String category, String q, int page, Model model) {
        String keyword = SearchKeyword.of(q);
        PageResult<Item> items = itemService.list(category, keyword, page);
        model.addAttribute("keyword", keyword);
        model.addAttribute("items", items.rows());
        model.addAttribute("category", category);
        model.addAttribute("nextPage", items.hasNext() ? items.page() + 1 : null);
        return "item/list";
    }

    // 상품 상세 정보 조회
    @GetMapping("/detail/{id}")
    public String detail(@PathVariable Long id,
                         @AuthenticationPrincipal PrincipalUserDetails principal,
                         Model model) {

        // 상품 정보 조회
        Item item = itemService.detail(id);

        // 첨부파일 조회 (첫 번째 첨부만 사용)
        List<ItemAttachment> attachments = itemAttachmentService.findByItemId(id);
        ItemAttachment attachment = !attachments.isEmpty() ? attachments.get(0) : null;

        // 모델에 상품과 첨부파일 정보 추가
        model.addAttribute("item", item);
        model.addAttribute("attachment", attachment);

        // 로그인 사용자 상태 정보 추가
        if (principal != null) {
            Long userId = principal.getUser().getId();
            String status = userService.findUserStatus(userId);
            String statusPlan = userService.findById(userId).getStatusPlan();

            model.addAttribute("accountStatus", status);
            model.addAttribute("statusPlan", statusPlan);
        } else {
            model.addAttribute("accountStatus", null);
            model.addAttribute("statusPlan", null);
        }
        return "item/detail";
    }
}