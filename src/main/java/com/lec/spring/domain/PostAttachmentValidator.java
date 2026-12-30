package com.lec.spring.domain;

import com.lec.spring.service.FileStorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.stereotype.Component;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@Component
@RequiredArgsConstructor
public class PostAttachmentValidator implements Validator {
	
	private final FileStorageService fileStorageService;
	
	@Override
	public boolean supports(Class<?> clazz) {
		return MultipartFile.class.isAssignableFrom(clazz);
	}
	
	@Override
	public void validate(Object target, Errors errors) {
		MultipartFile file = (MultipartFile) target;

		// - 요청 MIME이 아니라 실제 파일 내용으로 확인
		if (!fileStorageService.isImage(file)) {
			log.warn("event=POST_IMAGE_REJECTED reasonCode=IMAGE_UNSUPPORTED sizeBytes={}", file.getSize());
			errors.rejectValue("fileList", FileStorageService.REJECT_MESSAGE);
		}
	}
	
}
