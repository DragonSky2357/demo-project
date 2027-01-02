package com.example.demo.order;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

// 클라이언트는 상품 ID와 수량만 전달하며 가격은 전달하지 않습니다.
public record OrderItemRequest(
        // 주문할 products.id입니다.
        @NotNull @Positive Long productId,
        // 재고에서 예약할 양수 수량입니다.
        @NotNull @Positive Integer quantity) {
}
