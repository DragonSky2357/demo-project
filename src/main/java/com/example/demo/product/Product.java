package com.example.demo.product;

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
@Table(name = "products")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
// 주문 재고 처리에 필요한 가격·재고·수정 감사 필드만 매핑합니다.
public class Product {
    // AUTO_INCREMENT 상품 PK이며 주문 요청의 productId와 연결합니다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // 주문 당시 단가의 원본입니다. 클라이언트의 가격값은 사용하지 않습니다.
    @Column(name = "price", nullable = false, precision = 10, scale = 2)
    private BigDecimal price;

    // 주문 생성 시 차감하고 주문 취소 시 복구하는 현재 재고입니다.
    @Column(name = "stock", nullable = false)
    private int stock;

    // 마지막 재고 변경을 수행한 사용자 ID 문자열입니다.
    @Column(name = "updated_by", length = 50)
    private String updatedBy;

    // 마지막 재고 변경 시각입니다.
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public void changeStock(int stock, String actor, LocalDateTime changedAt) {
        // 음수 재고를 막고 재고 변경자와 변경 시각을 함께 기록합니다.
        if (stock < 0) {
            throw new IllegalArgumentException("Stock cannot be negative.");
        }
        this.stock = stock;
        this.updatedBy = actor;
        this.updatedAt = changedAt;
    }
}
