package com.lec.spring.controller;

import com.lec.spring.domain.BrandAttachment;
import com.lec.spring.security.ResourceAccess;
import com.lec.spring.service.BrandAttachmentService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

@Controller
@RequestMapping("/brand/attachment")
public class BrandAttachmentController {

    @Value("${app.upload.path.brand}")
    private String uploadDirBrand;

    private final BrandAttachmentService brandAttachmentService;
    private final ResourceAccess resourceAccess;

    public BrandAttachmentController(BrandAttachmentService brandAttachmentService, ResourceAccess resourceAccess) {
        this.brandAttachmentService = brandAttachmentService;
        this.resourceAccess = resourceAccess;
    }

    // 브랜드 첨부파일 업로드 요청
    @PostMapping("/upload")
    @ResponseBody   // 결과 문자열을 HTTP 응답 본문으로 바로 반환
    public String upload(@RequestParam("file") MultipartFile file) {
        // - 브랜드 번호는 요청값이 아니라 로그인 정보에서 가져옴
        Long brandId = resourceAccess.requireBrandId();
        if (file == null || file.isEmpty()) {
            return "파일이 없습니다.";
        }

        try {
            // 업로드 폴더가 존재하지 않으면 생성
            Path uploadPath = Paths.get(uploadDirBrand);
            if (!Files.exists(uploadPath)) {
                Files.createDirectories(uploadPath);
            }

            // 파일 이름에 UUID를 붙여 저장명 생성
            String savedName = UUID.randomUUID() + "_" + file.getOriginalFilename();
            Path filePath = uploadPath.resolve(savedName);

            // 파일 저장 (Spring 제공 메서드 사용)
            file.transferTo(filePath.toFile());

            // DB에 파일 정보 저장
            BrandAttachment attachment = new BrandAttachment();
            attachment.setBrandId(brandId);
            attachment.setSourcename(file.getOriginalFilename());
            attachment.setFilename(savedName);

            brandAttachmentService.save(attachment);
            return "업로드 성공";

        } catch (IOException e) {
            return "업로드 실패: " + e.getMessage();
        }
    }

    // 첨부파일 삭제 요청을 처리
    @PostMapping("/delete")
    public String delete(@RequestParam("id") Long id, RedirectAttributes redirectAttributes) {
        // - 남의 첨부는 403, 없는 첨부는 404. 확인이 끝난 뒤에만 파일 삭제
        BrandAttachment attachment = resourceAccess.requireBrandAttachmentOwner(id);
        brandAttachmentService.deleteById(id);
        File file = new File(uploadDirBrand + File.separator + attachment.getFilename());
        if (file.exists()) {
            file.delete();
        }
        redirectAttributes.addFlashAttribute("msg", "첨부파일이 삭제되었습니다.");

        return "redirect:/brand/mypage/update";
    }

}
