package com.lec.spring.config;

// - 비밀번호가 맞더라도 로그인할 수 없는 계정의 안내 문구. 로그인할 수 있으면 null
interface RejectableAccount {
    String getRejectReason();
}
