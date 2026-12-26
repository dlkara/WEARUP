package com.lec.spring.domain;

import com.lec.spring.security.PasswordPolicy;
import org.springframework.stereotype.Component;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;

@Component
public class UserUpdateValidator implements Validator {

    @Override
    public boolean supports(Class<?> clazz) {
        return UserUpdateForm.class.isAssignableFrom(clazz);
    }

    @Override
    public void validate(Object target, Errors errors) {
        UserUpdateForm user = (UserUpdateForm) target;

        // 이름 : 필수 입력
        if (user.getName() == null || user.getName().trim().isEmpty()) {
            errors.rejectValue("name", null, "이름은 필수입니다.");
        }

        // 이메일 : 값이 비어있으면 통과, 비어있지 않으면 이메일 형식 검증 필요
        String email = user.getEmail();
        if (email != null && !email.isBlank()) {
            String trimmedEmail = email.trim();
            String emailRegex = "^[A-Za-z0-9_.\\-]+@[A-Za-z0-9\\-]+\\.[A-Za-z]{2,6}$";
            if (!trimmedEmail.matches(emailRegex)) {
                errors.rejectValue("email", null, "이메일 형식이 아닙니다.");
            }
        }
        
        // 전화번호 : 값이 비어있으면 통과, 비어있지 않으면 숫자와 하이픈(-)만 가능
        String phone = user.getPhoneNum();
        if (phone != null && !phone.isBlank()) {
            String trimmedPhone = phone.trim();
            if (!trimmedPhone.matches("[0-9\\-]+")) {
                errors.rejectValue("phoneNum", null, "전화번호는 숫자와 하이픈(-)만 입력 가능합니다.");
            }
        }
    }

    // - 새 비밀번호를 입력했을 때만 검사. 로그인된 화면을 남이 써도 바꾸지 못하게 현재 비밀번호 확인
    public void validatePassword(UserUpdateForm user, boolean currentPasswordMatches, Errors errors) {
        if (!user.wantsPasswordChange()) return;

        if (!currentPasswordMatches) {
            errors.rejectValue("currentPassword", null, "현재 비밀번호가 일치하지 않습니다.");
        }
        String passwordError = PasswordPolicy.rejectReason(user.getPassword());
        if (passwordError != null) {
            errors.rejectValue("password", null, passwordError);
        }
        if (user.getPassword() == null || !user.getPassword().equals(user.getRePassword())) {
            errors.rejectValue("rePassword", null, "비밀번호가 일치하지 않습니다.");
        }
    }
}
