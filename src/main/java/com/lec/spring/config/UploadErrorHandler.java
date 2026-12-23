package com.lec.spring.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.nio.charset.StandardCharsets;

@Slf4j
@ControllerAdvice
public class UploadErrorHandler {
    // - 이전 화면으로 돌아가 입력하던 내용을 유지
    private static final String BODY = """
            <!DOCTYPE html><html lang="ko"><head><meta charset="utf-8"><title>WEARUP</title></head><body>
            <script>alert("이미지는 한 장에 5MB, 한 번에 모두 합해 20MB까지 올릴 수 있습니다."); history.back();</script>
            </body></html>""";

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<String> tooLarge() {
        log.warn("event=UPLOAD_REJECTED reasonCode=SIZE_LIMIT_EXCEEDED");
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8)).body(BODY);
    }
}
