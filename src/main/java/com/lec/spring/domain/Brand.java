package com.lec.spring.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.*;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Brand {
    private Long id;
    private Long authId;

    private String name;

    private String username;
    @JsonIgnore // Json 으로 변환될 때 무시
    private String password;
    @ToString.Exclude   // toString() 메소드 생성 시 제외
    @JsonIgnore
    private String rePassword;

    private String phoneNum;
    private String email;

    private String description;
    private Boolean isActived;
    private String approval;   // PENDING, APPROVED, REJECTED
    private String logoFilename;

    public String getApprovalLabel() {
        return switch (approval) {
            case "APPROVED" -> "승인됨";
            case "REJECTED" -> "반려";
            default -> "승인 대기";
        };
    }
}
