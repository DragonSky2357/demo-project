package com.example.demo.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "order_items")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
// 주문 시점의 단가와 수량을 보관해 상품 가격이 바뀌어도 주문 금액을 유지합니다.
public class OrderItem {
    // AUTO_INCREMENT로 발급되는 주문 상세 PK입니다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 이 상세가 속한 주문의 ID입니다.
    @Column(name = "order_id", nullable = false)
    private Long orderId;

    // 주문한 상품 ID입니다. 사용자 입력에서 확인한 상품을 참조합니다.
    @Column(name = "product_id", nullable = false)
    private Long productId;

    // 주문 시점에 확정된 상품 수량입니다.
    @Column(name = "quantity", nullable = false)
    private int quantity;

    // products.price를 복사한 주문 시점 단가입니다.
    @Column(name = "price", nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    // 상세가 생성될 때 주문한 사용자의 ID 문자열입니다.
    @Column(name = "created_by", length = 50)
    private String createdBy;

    // 상세 행 생성 시각입니다.
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    // 상세 행의 마지막 변경자 ID 문자열입니다.
    @Column(name = "updated_by", length = 50)
    private String updatedBy;

    // 상세 행의 마지막 변경 시각입니다.
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public OrderItem(
            Long orderId,
            Long productId,
            int quantity,
            BigDecimal price,
            String actor,
            LocalDateTime now) {
        // 상세 행과 감사 필드에 같은 사용자와 시각을 저장합니다.
        this.orderId = orderId;
        this.productId = productId;
        this.quantity = quantity;
        this.price = price;
        this.createdBy = actor;
        this.createdAt = now;
        this.updatedBy = actor;
        this.updatedAt = now;
    }
}
