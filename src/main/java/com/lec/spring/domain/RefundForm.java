package com.lec.spring.domain;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class RefundForm {
    @NotNull(message = "환급 금액을 입력해주세요.")
    @Min(value = 10000, message = "최소 환급 금액은 10,000원부터 가능합니다.")
    private Integer amount;
}
