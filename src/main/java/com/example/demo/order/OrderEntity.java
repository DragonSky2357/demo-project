package com.example.demo.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
@Table(name = "orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
// 주문 상태와 총액을 저장합니다. 주문 상세는 OrderItem 테이블에서 별도로 조회합니다.
public class OrderEntity {
    // AUTO_INCREMENT로 발급되는 주문 PK입니다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // JWT 이메일에 대응하는 users.id입니다.
    @Column(name = "user_id", nullable = false)
    private Long userId;

    // 상세 단가 × 수량의 합이며 DECIMAL(12,2)로 저장합니다.
    @Column(name = "total_price", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalPrice;

    // DB enum 값과 동일한 이름(PENDING, PAID, CANCELLED)으로 저장합니다.
    // DB enum 문자열을 Java 주문 상태로 매핑합니다.
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private OrderStatus status;

    // 주문이 처음 생성된 시각입니다.
    @Column(name = "ordered_at")
    private LocalDateTime orderedAt;

    // 생성 시점의 사용자 ID 문자열입니다.
    @Column(name = "created_by", length = 50)
    private String createdBy;

    // 주문 행이 만들어진 시각입니다.
    @Column(name = "created_at")
    private LocalDateTime createdAt;

    // 마지막으로 주문을 수정하거나 취소한 사용자 ID 문자열입니다.
    @Column(name = "updated_by", length = 50)
    private String updatedBy;

    // 마지막 주문 헤더 변경 시각입니다.
    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public OrderEntity(Long userId, BigDecimal totalPrice, String actor, LocalDateTime now) {
        // 생성 직후 주문은 결제 전 상태이며 DB 기본값에 의존하지 않고 필요한 값을 채웁니다.
        this.userId = userId;
        this.totalPrice = totalPrice;
        this.status = OrderStatus.PENDING;
        this.orderedAt = now;
        this.createdBy = actor;
        this.createdAt = now;
        this.updatedBy = actor;
        this.updatedAt = now;
    }

    public void replaceItems(BigDecimal totalPrice, String actor, LocalDateTime now) {
        // 상세 교체에 맞춰 총액과 수정 감사 정보를 갱신합니다.
        this.totalPrice = totalPrice;
        this.updatedBy = actor;
        this.updatedAt = now;
    }

    public void cancel(String actor, LocalDateTime now) {
        // 주문 행은 보존하고 상태만 취소로 바꿔 주문 이력을 유지합니다.
        this.status = OrderStatus.CANCELLED;
        this.updatedBy = actor;
        this.updatedAt = now;
    }
}
