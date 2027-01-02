package com.example.demo.order;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public record OrderResponse(
        Long id,
        Long userId,
        BigDecimal totalPrice,
        OrderStatus status,
        LocalDateTime orderedAt,
        List<Item> items) {

    public record Item(Long id, Long productId, int quantity, BigDecimal unitPrice) {
    }
}
