package com.example.demo.order;

// DDL의 orders.status enum 값과 이름을 맞춥니다.
public enum OrderStatus {
    // 생성된 뒤 결제 전이며 상품 재고가 예약된 상태입니다.
    PENDING,
    // 결제 완료 상태입니다. 결제 처리 API는 별도로 구현해야 합니다.
    PAID,
    // 주문은 보존하고 상태만 취소로 바꾼 결과입니다.
    CANCELLED
}
