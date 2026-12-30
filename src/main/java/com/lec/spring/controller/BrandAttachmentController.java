package com.lec.spring.controller;

import com.lec.spring.domain.BrandAttachment;
import com.lec.spring.security.ResourceAccess;
import com.lec.spring.service.BrandAttachmentService;
import com.lec.spring.service.FileStorageService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;

@Controller
@RequestMapping("/brand/attachment")
public class BrandAttachmentController {

    @Value("${app.upload.path.brand}")
    private String uploadDirBrand;

    private final BrandAttachmentService brandAttachmentService;
    private final ResourceAccess resourceAccess;
    private final FileStorageService fileStorageService;

    public BrandAttachmentController(BrandAttachmentService brandAttachmentService, ResourceAccess resourceAccess, FileStorageService fileStorageService) {
        this.brandAttachmentService = brandAttachmentService;
        this.resourceAccess = resourceAccess;
        this.fileStorageService = fileStorageService;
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
        if (!fileStorageService.isImage(file)) {
            return FileStorageService.REJECT_MESSAGE;
        }

        try {
            FileStorageService.StoredFile stored = fileStorageService.store(uploadDirBrand, file);

            // DB에 파일 정보 저장
            BrandAttachment attachment = new BrandAttachment();
            attachment.setBrandId(brandId);
            attachment.setSourcename(stored.sourcename());
            attachment.setFilename(stored.filename());

            brandAttachmentService.save(attachment);
            return "업로드 성공";

        } catch (IOException e) {
            // - 서버 경로가 드러날 수 있어 예외 메시지는 응답에 넣지 않음
            return "업로드 실패";
        }
    }

    // 첨부파일 삭제 요청을 처리
    @PostMapping("/delete")
    public String delete(@RequestParam("id") Long id, RedirectAttributes redirectAttributes) {
        // - 남의 첨부는 403, 없는 첨부는 404. 확인이 끝난 뒤에만 파일 삭제
        BrandAttachment attachment = resourceAccess.requireBrandAttachmentOwner(id);
        brandAttachmentService.deleteById(id);
        fileStorageService.delete(uploadDirBrand, attachment.getFilename());
        redirectAttributes.addFlashAttribute("msg", "첨부파일이 삭제되었습니다.");

        return "redirect:/brand/mypage/update";
    }

}
