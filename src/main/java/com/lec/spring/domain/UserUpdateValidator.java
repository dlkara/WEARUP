package com.lec.spring.domain;

import java.util.Objects;
import com.lec.spring.security.EmailPolicy;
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
        String emailError = EmailPolicy.rejectReason(email);
        if (emailError != null) errors.rejectValue("email", null, emailError);
        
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
    public void validatePassword(UserUpdateForm user, String storedEmail, boolean currentPasswordMatches, Errors errors) {
        // - 이메일을 바꾸면 비밀번호 찾기로 계정을 가져갈 수 있으므로 같은 기준 적용
        boolean emailChanged = !Objects.equals(EmailPolicy.normalize(storedEmail), EmailPolicy.normalize(user.getEmail()));
        if (!user.wantsPasswordChange()) {
            if (emailChanged && !currentPasswordMatches) {
                errors.rejectValue("currentPassword", null, "이메일을 바꾸려면 현재 비밀번호를 입력해 주세요.");
            }
            return;
        }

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
