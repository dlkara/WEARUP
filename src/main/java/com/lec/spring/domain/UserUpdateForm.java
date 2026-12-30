package com.lec.spring.domain;

import lombok.Data;
import lombok.ToString;

/**
 * - 회원이 직접 바꿀 수 있는 항목만 받는 입력 모델
 * - 회원 번호는 받지 않고 로그인 정보에서만 가져옴
 */
@Data
public class UserUpdateForm {

    // - 화면 표시용. 요청값은 저장에 사용하지 않음
    private String username;

    private String name;
    @ToString.Exclude
    private String currentPassword;
    @ToString.Exclude
    private String password;
    @ToString.Exclude
    private String rePassword;
    private String email;
    private String phoneNum;
    private String zipcode;
    private String address;
    private String addressDetail;

    // - 새 비밀번호를 비워 두면 기존 비밀번호 유지
    public boolean wantsPasswordChange() {
        return (password != null && !password.isEmpty()) || (rePassword != null && !rePassword.isEmpty());
    }

    public static UserUpdateForm from(User user) {
        UserUpdateForm form = new UserUpdateForm();
        form.setUsername(user.getUsername());
        form.setName(user.getName());
        form.setEmail(user.getEmail());
        form.setPhoneNum(user.getPhoneNum());
        form.setZipcode(user.getZipcode());
        form.setAddress(user.getAddress());
        form.setAddressDetail(user.getAddressDetail());
        return form;
    }
}
