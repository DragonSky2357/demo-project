package com.example.demo.user;

import java.time.LocalDateTime;

// API 응답 전용 객체로 비밀번호 필드는 의도적으로 포함하지 않습니다.
public record UserResponse(Long id, String name, String email, LocalDateTime createdAt, LocalDateTime updatedAt) {
    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getName(), user.getEmail(), user.getCreatedAt(), user.getUpdatedAt());
    }
}
