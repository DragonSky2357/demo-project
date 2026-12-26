package com.example.demo.auth;

// 발급한 액세스 토큰과 토큰 만료 시간(초)을 반환합니다.
public record LoginResponse(String accessToken, String tokenType, long expiresIn) {
}
