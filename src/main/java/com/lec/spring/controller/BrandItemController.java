package com.lec.spring.controller;

import com.lec.spring.config.PrincipalBrandDetails;
import com.lec.spring.domain.BrandItemValidator;
import com.lec.spring.domain.Item;
import com.lec.spring.domain.ItemAttachment;
import com.lec.spring.service.FileStorageService;
import com.lec.spring.service.ItemAttachmentService;
import com.lec.spring.service.ItemService;
import com.lec.spring.security.ResourceAccess;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.util.List;

@Controller
@RequestMapping("/brand")
public class BrandItemController {

    private final ItemService itemService;
    private final ItemAttachmentService itemAttachmentService;
    private final ResourceAccess resourceAccess;
    private final FileStorageService fileStorageService;

    @Value("${app.upload.path.item}")
    private String uploadDirItem;

    public BrandItemController(ItemService itemService, ItemAttachmentService itemAttachmentService, ResourceAccess resourceAccess,
                               FileStorageService fileStorageService) {
        this.itemService = itemService;
        this.itemAttachmentService = itemAttachmentService;
        this.resourceAccess = resourceAccess;
        this.fileStorageService = fileStorageService;
    }

    // 상품 등록 폼으로 이동
    @GetMapping("/item/write")
    public String write(Model model) {
        model.addAttribute("item", new Item());     // 빈 Item 객체 전달
        return "brand/item/write";
    }

    // 상품 등록 처리
    @PostMapping("/item/write")
    public String writeOk(@ModelAttribute("item") Item item,
                          BindingResult result,
                          @RequestParam("itemImage") MultipartFile itemImage,
                          @AuthenticationPrincipal PrincipalBrandDetails principal,
                          RedirectAttributes redirectAttributes,
                          Model model) {

        // 상품 유효성 검사
        new BrandItemValidator().validate(item, result);

        // 이미지 없을 경우 오류 처리
        if (itemImage == null || itemImage.isEmpty()) {
            model.addAttribute("error_file", "상품 이미지는 필수입니다.");
            result.reject("error_file");
        } else if (!fileStorageService.isImage(itemImage)) {
            model.addAttribute("error_file", FileStorageService.REJECT_MESSAGE);
            result.reject("error_file");
        }

        // 브랜드 정보 및 존재 여부 설정
        item.setBrand(principal.getBrand());
        item.setIsExist(true);

        // 유효성 에러 발생 시 폼으로 복귀
        if (result.hasErrors()) {
            for (FieldError error : result.getFieldErrors()) {
                model.addAttribute("error_" + error.getField(), error.getDefaultMessage());
            }

            // 선택한 파일명 flash
            if (itemImage != null && !itemImage.isEmpty()) {
                model.addAttribute("selectedFileName", itemImage.getOriginalFilename());
            }

            return "brand/item/write";
        }

        // DB 저장
        itemService.save(item);

        // 파일 저장
        if (itemImage != null && !itemImage.isEmpty()) {
            try {
                FileStorageService.StoredFile stored = fileStorageService.store(uploadDirItem, itemImage);

                ItemAttachment attach = new ItemAttachment();
                attach.setItemId(item.getId());
                attach.setSourcename(stored.sourcename());
                attach.setFilename(stored.filename());

                itemAttachmentService.save(attach);

            } catch (IOException e) {
                redirectAttributes.addFlashAttribute("error", "파일 저장 실패");
            }
        }

        model.addAttribute("item", item);
        model.addAttribute("result", 1);
        return "brand/item/writeOk";
    }


    @GetMapping("/list")
    public String list(@AuthenticationPrincipal PrincipalBrandDetails principal, Model model) {
        Long brandId = principal.getBrand().getId();
        List<Item> itemList = itemService.findByBrandId(brandId);


        model.addAttribute("itemList", itemList);
        return "brand/list";
    }

    @GetMapping("/item/detail/{id}")
    public String detail(@PathVariable Long id, Model model) {
        Item item = itemService.detail(id);
        List<ItemAttachment> attachments = itemAttachmentService.findByItemId(id);
        ItemAttachment attachment = !attachments.isEmpty() ? attachments.get(0) : null;

        model.addAttribute("item", item);
        model.addAttribute("attachment", attachment);
        return "brand/item/detail";
    }

    @GetMapping("/item/update/{id}")
    public String update(@PathVariable Long id, Model model,
                         @AuthenticationPrincipal PrincipalBrandDetails principal) {

        Item item = itemService.detail(id);
        if (!item.getBrand().getId().equals(principal.getBrand().getId())) {
            return "redirect:/brand/list";
        }

        List<ItemAttachment> attachments = itemAttachmentService.findByItemId(id);
        ItemAttachment attachment = !attachments.isEmpty() ? attachments.get(0) : null;

        model.addAttribute("item", item);
        model.addAttribute("attachment", attachment);
        model.addAttribute("rented", itemService.isRented(id));
        return "brand/item/update";
    }

    @PostMapping("/item/update")
    public String updateOk(@ModelAttribute Item item,
                           BindingResult result,
                           @RequestParam(value = "itemImage", required = false) MultipartFile itemImage,
                           @AuthenticationPrincipal PrincipalBrandDetails principal,
                           RedirectAttributes redirectAttributes,
                           Model model) {

        // - 다른 브랜드의 상품이면 검증 화면 표시나 이미지 교체 전에 거부
        Item saved = resourceAccess.requireItemOwner(item.getId());

        // - 삭제 여부는 요청값을 무시하고 저장된 값을 씀. 수정 화면으로 상품을 지우지 못하게 함 (삭제는 삭제 요청으로만)
        item.setIsExist(saved.getIsExist());

        // - 대여 가능 선택을 중지 여부로 바꿔 저장. 검증 실패 화면에도 같은 값을 유지
        // - 대여 중인 상품은 이 값을 바꿔도 반납 전까지 대여 불가
        item.setIsPaused(Boolean.FALSE.equals(item.getIsAvailable()));

        new BrandItemValidator().validate(item, result);
        if (itemImage != null && !itemImage.isEmpty() && !fileStorageService.isImage(itemImage)) {
            model.addAttribute("error_file", FileStorageService.REJECT_MESSAGE);
            result.reject("error_file");
        }

        if (result.hasErrors()) {
            result.getFieldErrors().forEach(error ->
                    model.addAttribute("error_" + error.getField(), error.getDefaultMessage())
            );
            item.setBrand(principal.getBrand());
            model.addAttribute("item", item);
            model.addAttribute("rented", itemService.isRented(item.getId()));

            List<ItemAttachment> attachments = itemAttachmentService.findByItemId(item.getId());
            if (!attachments.isEmpty()) {
                model.addAttribute("attachment", attachments.get(0));
            }

            if (itemImage != null && !itemImage.isEmpty()) {
                model.addAttribute("selectedFileName", itemImage.getOriginalFilename());
            }

            return "brand/item/update";
        }

        item.setBrand(principal.getBrand());
        if (item.getIsExist() == null) item.setIsExist(true);
        itemService.update(item);

        if (itemImage != null && !itemImage.isEmpty()) {
            List<ItemAttachment> before = itemAttachmentService.findByItemId(item.getId());
            for (ItemAttachment old : before) {
                itemAttachmentService.deleteById(old.getId());
            }

            try {
                FileStorageService.StoredFile stored = fileStorageService.store(uploadDirItem, itemImage);

                ItemAttachment attach = new ItemAttachment();
                attach.setItemId(item.getId());
                attach.setSourcename(stored.sourcename());
                attach.setFilename(stored.filename());

                itemAttachmentService.save(attach);

            } catch (IOException e) {
                redirectAttributes.addFlashAttribute("error", "파일 저장 실패");
                return "redirect:/brand/item/update/" + item.getId();
            }
        }

        model.addAttribute("result", 1);
        return "brand/item/updateOk";
    }

    @PostMapping("/item/delete")
    public String deleteItem(@RequestParam Long id,
                             @AuthenticationPrincipal PrincipalBrandDetails principal,
                             Model model) {

        Item item = itemService.detail(id);
        if (!item.getBrand().getId().equals(principal.getBrand().getId())) {
            return "redirect:/brand/list";
        }

        itemService.markAsNotExist(id);

        model.addAttribute("result", 1);
        return "brand/item/deleteOk";
    }


}