package com.lec.spring.controller;

import com.lec.spring.security.EmailPolicy;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import com.lec.spring.config.PrincipalBrandDetails;
import com.lec.spring.domain.Brand;
import com.lec.spring.domain.BrandAttachment;
import com.lec.spring.domain.BrandMypageValidator;
import com.lec.spring.domain.Rental;
import com.lec.spring.service.BrandAttachmentService;
import com.lec.spring.service.BrandService;
import com.lec.spring.service.FileStorageService;
import com.lec.spring.service.RentalService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.crypto.password.PasswordEncoder;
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
public class BrandController {

    private final BrandService brandService;
    private final PasswordEncoder passwordEncoder;
    private final BrandAttachmentService brandAttachmentService;
    private final RentalService rentalService;
    private final FileStorageService fileStorageService;

    // 업로드 디렉토리 설정값 주입
    @Value("${app.upload.path.brand}")
    private String uploadDirBrand;

    public BrandController(BrandService brandService, PasswordEncoder passwordEncoder, BrandAttachmentService brandAttachmentService, RentalService rentalService, FileStorageService fileStorageService) {
        this.brandService = brandService;
        this.passwordEncoder = passwordEncoder;
        this.brandAttachmentService = brandAttachmentService;
        this.rentalService = rentalService;
        this.fileStorageService = fileStorageService;
    }

    // 마이페이지 상세보기
    @GetMapping("/mypage/detail")
    public String mypageDetail(@AuthenticationPrincipal PrincipalBrandDetails principal, Model model) {
        Long brandId = principal.getBrand().getId();
        Brand brand = brandService.myDetail(brandId);
        model.addAttribute("brand", brand);

        List<BrandAttachment> attachments = brandAttachmentService.findByBrandId(brandId);
        model.addAttribute("attachments", attachments);

        return "brand/mypage/detail";
    }

    // 마이페이지 수정
    @GetMapping("/mypage/update")
    public String myUpdate(@AuthenticationPrincipal PrincipalBrandDetails principal, Model model) {
        Long brandId = principal.getBrand().getId();
        model.addAttribute("brand", brandService.selectById(brandId));

        List<BrandAttachment> attachments = brandAttachmentService.findByBrandId(brandId);
        model.addAttribute("attachments", attachments);

        return "brand/mypage/update";
    }

    // 마이페이지 수정 처리
    @PostMapping("/mypage/update")
    public String myUpdateOk(
            @RequestParam(required = false) MultipartFile logo,
            @RequestParam(required = false) String password,
            @RequestParam(required = false) String password2,
            @RequestParam(required = false) String currentPassword,
            @Valid Brand brand,
            BindingResult result,
            @AuthenticationPrincipal PrincipalBrandDetails principal,
            RedirectAttributes redirectAttributes,
            Model model
    ) {
        BrandMypageValidator validator = new BrandMypageValidator();
        boolean currentPasswordMatches = currentPassword != null && passwordEncoder.matches(currentPassword,
                brandService.selectById(principal.getBrand().getId()).getPassword());
        validator.validatePasswords(password, password2, currentPasswordMatches, result);
        validator.validateEmail(brand.getEmail(), brandService.selectById(principal.getBrand().getId()).getEmail(), currentPasswordMatches, result);
        brand.setEmail(EmailPolicy.normalize(brand.getEmail()));
        validator.validate(brand, result);
        if (logo != null && !logo.isEmpty() && !fileStorageService.isImage(logo)) {
            redirectAttributes.addFlashAttribute("error_logo", FileStorageService.REJECT_MESSAGE);
            result.reject("error_logo");
        }

        if (result.hasErrors()) {
            redirectAttributes.addFlashAttribute("phoneNum", brand.getPhoneNum());
            redirectAttributes.addFlashAttribute("email", brand.getEmail());
            redirectAttributes.addFlashAttribute("description", brand.getDescription());
            redirectAttributes.addFlashAttribute("passwordFields", password != null && !password.isBlank());
            for (FieldError err : result.getFieldErrors()) {
                redirectAttributes.addFlashAttribute("error_" + err.getField(), err.getDefaultMessage());
            }
            return "redirect:/brand/mypage/update";
        }

        Long brandId = principal.getBrand().getId();
        brand.setId(brandId);

        // 비밀번호 변경 처리
        if (password != null && !password.isBlank()) {
            brand.setPassword(passwordEncoder.encode(password));
        } else {
            Brand current = brandService.selectById(principal.getBrand().getId());
            brand.setPassword(current.getPassword());
        }

        // 브랜드 정보 업데이트
        brandService.myUpdate(brand);

        // 로고 이미지 변경 처리
        if (logo != null && !logo.isEmpty()) {

            List<BrandAttachment> beforeImg = brandAttachmentService.findByBrandId(brandId);

            // - 새 로고를 저장한 뒤에 이전 로고 삭제
            FileStorageService.StoredFile stored;
            try {
                stored = fileStorageService.store(uploadDirBrand, logo);
            } catch (IOException e) {
                redirectAttributes.addFlashAttribute("error_logo", "파일 저장 중 오류가 발생했습니다.");
                return "redirect:/brand/mypage/update";
            }

            for (BrandAttachment old : beforeImg) {
                brandAttachmentService.deleteById(old.getId());
                fileStorageService.delete(uploadDirBrand, old.getFilename());
            }

            BrandAttachment newAttachment = new BrandAttachment();
            newAttachment.setBrandId(brandId);
            newAttachment.setSourcename(stored.sourcename());
            newAttachment.setFilename(stored.filename());

            brandAttachmentService.save(newAttachment);
        }


        int resultUpdate = brandService.myUpdate(brand);

        model.addAttribute("result", resultUpdate);
        model.addAttribute("brand", brand);

        return "brand/mypage/updateOk";
    }

    // 브랜드 탈퇴 처리
    @PostMapping("/mypage/delete")
    public String myDeleteOk(@AuthenticationPrincipal PrincipalBrandDetails principal,
                             HttpServletRequest request, HttpServletResponse response) {
        Long brandId = principal.getBrand().getId();
        brandService.myDelete(brandId);
        new SecurityContextLogoutHandler().logout(request, response, null);
        return "brand/mypage/deleteOk";
    }

    // 배송 관리
    @GetMapping("/delivery/list")
    public String deliveryList(@AuthenticationPrincipal PrincipalBrandDetails principal, Model model) {
        Long brandId = principal.getBrand().getId();
        List<Rental> rentals = rentalService.findRentalsByBrandId(brandId);
        model.addAttribute("rentals", rentals);

        return "brand/delivery/list";
    }

    @PostMapping("/delivery/complete")
    @ResponseBody
    public String completeDelivery(@RequestParam("rentalId") Long rentalId) {
        int result = rentalService.completeDelivery(rentalId);
        return result > 0 ? "OK" : "FAIL";
    }
}
