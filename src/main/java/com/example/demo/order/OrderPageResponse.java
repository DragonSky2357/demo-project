package com.example.demo.order;

import java.util.List;

// 본인 주문 목록과 페이지 정보를 함께 반환합니다.
public record OrderPageResponse(
        // 현재 페이지에 포함된 주문과 상세입니다.
        List<OrderResponse> content,
        // 0부터 시작하는 현재 페이지 번호입니다.
        int page,
        // 요청한 페이지 크기입니다.
        int size,
        // 로그인 사용자의 전체 주문 수입니다.
        long totalElements,
        // 전체 페이지 수입니다.
        int totalPages) {
}
