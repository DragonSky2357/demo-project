package com.example.demo.security;

import java.security.Principal;

// 검증된 JWT subject를 컨트롤러에서 타입 안전하게 받기 위한 현재 로그인 사용자 정보입니다.
public record LoginUser(
        // 로그인 JWT subject이자 UserRepository 조회에 사용할 이메일입니다.
        String email) implements Principal {
    // Principal 인터페이스에 이메일을 사용자 이름으로 제공합니다.
    @Override
    public String getName() {
        return email;
    }
}
