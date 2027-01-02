package com.example.demo.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

// 주문 헤더와 주문 당시 단가를 가진 상세 목록을 반환합니다.
public record OrderResponse(
        // 주문 PK입니다.
        Long id,
        // 주문한 사용자 PK입니다.
        Long userId,
        // 각 상세의 주문 당시 단가와 수량으로 계산한 총액입니다.
        BigDecimal totalPrice,
        // 결제 대기, 결제 완료 또는 취소 상태입니다.
        OrderStatus status,
        // 주문 생성 시각입니다.
        LocalDateTime orderedAt,
        // 상품별 주문 수량과 주문 시점 단가 목록입니다.
        List<Item> items) {

    // unitPrice는 order_items.price에 저장된 주문 시점 단가입니다.
    public record Item(
            // 주문 상세 행의 PK입니다.
            Long id,
            // 주문된 상품의 PK입니다.
            Long productId,
            // 주문 당시 확정한 수량입니다.
            int quantity,
            // 주문 상세에 보관된 상품 단가입니다.
            BigDecimal unitPrice) {
    }
}
