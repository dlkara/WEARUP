package com.lec.spring.domain;

import com.lec.spring.security.EmailPolicy;
import java.util.Objects;
import com.lec.spring.security.PasswordPolicy;
import com.lec.spring.domain.Brand;
import org.springframework.stereotype.Component;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;

@Component
public class BrandMypageValidator implements Validator {

    @Override
    public boolean supports(Class<?> clazz) {
        return Brand.class.isAssignableFrom(clazz);
    }

    @Override
    public void validate(Object target, Errors errors) {
        Brand brand = (Brand) target;

        if (brand.getPhoneNum() == null || brand.getPhoneNum().trim().isEmpty()) {
            errors.rejectValue("phoneNum", null, "대표번호는 필수입니다.");
        }
    }

    // - 새 비밀번호를 입력했을 때만 검사
    public void validatePasswords(String password, String password2, boolean currentPasswordMatches, Errors errors) {
        if (password == null || password.isBlank()) return;

        String passwordError = PasswordPolicy.rejectReason(password);
        if (!currentPasswordMatches) {
            errors.rejectValue("password", null, "현재 비밀번호가 일치하지 않습니다.");
        } else if (passwordError != null) {
            errors.rejectValue("password", null, passwordError);
        } else if (!password.equals(password2)) {
            errors.rejectValue("password", null, "비밀번호가 일치하지 않습니다.");
        }
    }

    // - 이메일을 바꾸면 비밀번호 찾기로 계정을 가져갈 수 있으므로 현재 비밀번호 확인
    public void validateEmail(String email, String storedEmail, boolean currentPasswordMatches, Errors errors) {
        String emailError = EmailPolicy.rejectReason(email);
        if (emailError != null) {
            errors.rejectValue("email", null, emailError);
        } else if (!currentPasswordMatches && !Objects.equals(EmailPolicy.normalize(email), storedEmail)) {
            errors.rejectValue("email", null, "이메일을 바꾸려면 현재 비밀번호를 입력해 주세요.");
        }
    }
}
