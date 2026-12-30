package com.lec.spring.controller;

import com.lec.spring.security.EmailPolicy;
import com.lec.spring.security.PasswordPolicy;
import com.lec.spring.domain.Brand;
import com.lec.spring.domain.BrandAttachment;
import com.lec.spring.domain.User;
import com.lec.spring.domain.UserValidator;
import com.lec.spring.security.UsernamePolicy;
import com.lec.spring.service.BrandAttachmentService;
import com.lec.spring.service.BrandService;
import com.lec.spring.service.FileStorageService;
import com.lec.spring.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;

@Controller
@RequestMapping("/register")
public class RegisterController {

    @Value("${app.upload.path.brand}")
    private String uploadDirBrand;
    
    private final UserService userService;
    private final BrandService brandService;
    private final BrandAttachmentService brandAttachmentService;
    private final UserValidator userValidator;
    private final UsernamePolicy usernamePolicy;
    private final FileStorageService fileStorageService;

    public RegisterController(
            UserService userService,
            BrandService brandService,
            BrandAttachmentService brandAttachmentService,
            UserValidator userValidator,
            UsernamePolicy usernamePolicy,
            FileStorageService fileStorageService
    ) {
        this.userService = userService;
        this.brandService = brandService;
        this.brandAttachmentService = brandAttachmentService;
        this.userValidator = userValidator;
        this.usernamePolicy = usernamePolicy;
        this.fileStorageService = fileStorageService;
    }

    @InitBinder
    public void initBinder(WebDataBinder binder) {
        binder.setValidator(userValidator);
    }


    //회원가입
    @GetMapping("/kind")
    public void registerKind(){}

    
    @GetMapping("/user")
    public String registerUserForm(Model model) {
        model.addAttribute("user", new User());
        return "register/user";
    }

    @PostMapping("/user")
    public String processUserJoin(
            @ModelAttribute("user") User user,
            BindingResult result,
            RedirectAttributes redirectAttributes
    ) {
        userValidator.validate(user, result);

        if (result.hasErrors()) {
            return "register/user";
        }

        try {
            redirectAttributes.addFlashAttribute("result", userService.register(user));
        } catch (DuplicateKeyException e) {
            // - 동시에 같은 아이디로 가입하면 DB의 UNIQUE 제약에서 걸림
            result.rejectValue("username", null, "이미 존재하는 아이디입니다.");
            return "register/user";
        }
        return "redirect:/register/registerOk";
    }
    
    @GetMapping("/registerOk")
    public String registerOk() {
        return "register/registerOk";
    }

    
    @GetMapping("/brand")
    public void registerBrand(){}

    @PostMapping("/brand")
    public String processBrandJoin(
            @ModelAttribute Brand brand, // form에서 입력한 이름, 아이디, 비번 등을 자동으로 Brand 객체에 담아줌. 예: <input name="username"> → brand.getUsername()
            @RequestParam("logo") MultipartFile logo, //사용자가 첨부한 로고 이미지 파일을 logoFile이라는 변수로 받음. <input type="file" name="logo"> 이거 ㅇㅇ
            HttpServletRequest request, //사용자가 보낸 모든 요청 직접 확인할 수 있는 객체(rePassword 값 꺼내쓰려고)
            RedirectAttributes redirectAttributes //회원가입 실패 시 다시 회원가입 페이지로 돌아갈 때 이유를 같이 보내기 위해 사용
    ) {
        // 1. 입력값 검증
        boolean hasError  = false;
        
        // 1-1) 아이디 필수 입력, 1-2) 회원·브랜드 전체에서 중복 확인
        String usernameError = usernamePolicy.rejectReason(brand.getUsername());
        if (usernameError != null) {
            redirectAttributes.addFlashAttribute("error_username", usernameError);
            hasError = true;
        }
        // 1-3) 비밀번호 필수 입력
        String passwordError = PasswordPolicy.rejectReason(brand.getPassword());
        if (passwordError != null) {
            redirectAttributes.addFlashAttribute("error_password", passwordError);
            hasError = true;
        }
        // 1-4) 비밀번호 일치 확인
        String rePassword = request.getParameter("rePassword");
        if (brand.getPassword() == null || !brand.getPassword().equals(rePassword)) {
            redirectAttributes.addFlashAttribute("error_rePassword", "비밀번호가 일치하지 않습니다.");
            hasError = true;
        }
        // 1-5) 브랜드명 필수 입력
        if (brand.getName() == null || brand.getName().trim().isEmpty()) {
            redirectAttributes.addFlashAttribute("error_name", "브랜드명은 필수입니다.");
            hasError = true;
        }
        // 1-6) 대표전화번호 필수 입력
        if (brand.getPhoneNum() == null || brand.getPhoneNum().trim().isEmpty()) {
            redirectAttributes.addFlashAttribute("error_phoneNum", "전화번호는 필수입니다.");
            hasError = true;
        }
        
        String emailError = EmailPolicy.rejectReason(brand.getEmail());
        if (emailError != null) {
            redirectAttributes.addFlashAttribute("error_email", emailError);
            hasError = true;
        }
        brand.setEmail(EmailPolicy.normalize(brand.getEmail()));

        // 1-7) 로고는 선택이지만 올렸다면 이미지여야 함
        if (logo != null && !logo.isEmpty() && !fileStorageService.isImage(logo)) {
            redirectAttributes.addFlashAttribute("error_logo", FileStorageService.REJECT_MESSAGE);
            hasError = true;
        }
        
        // 2. 검증 실패 시 리다이렉트
        if (hasError) {
            redirectAttributes.addFlashAttribute("username", brand.getUsername());
            redirectAttributes.addFlashAttribute("name", brand.getName());
            redirectAttributes.addFlashAttribute("phoneNum", brand.getPhoneNum());
            
            return "redirect:/register/brand";
        }

        // 3. 회원가입 먼저 수행 (brand.id가 생성됨)
        try {
            redirectAttributes.addFlashAttribute("result", brandService.register(brand));
        } catch (DuplicateKeyException e) {
            // - 아이디 또는 브랜드명이 DB의 UNIQUE 제약과 충돌
            redirectAttributes.addFlashAttribute("error_username", "이미 사용 중인 아이디 또는 브랜드명입니다.");
            return "redirect:/register/brand";
        }

        // 4. 첨부파일 저장 (로고 업로드)
        if (logo != null && !logo.isEmpty()) {
            FileStorageService.StoredFile stored;
            try {
                stored = fileStorageService.store(uploadDirBrand, logo);
            } catch (IOException e) {
                redirectAttributes.addFlashAttribute("error", "파일 저장 중 오류가 발생했습니다.");
                return "redirect:/register/brand";
            }

            BrandAttachment attachment = new BrandAttachment();
            attachment.setBrandId(brand.getId());
            attachment.setSourcename(stored.sourcename());
            attachment.setFilename(stored.filename());

            brandAttachmentService.save(attachment);
        }
        
        redirectAttributes.addFlashAttribute("message", "가입 신청이 접수되었습니다. 관리자가 승인하면 로그인할 수 있습니다.");
        return "redirect:/register/registerOk";
    }

}
