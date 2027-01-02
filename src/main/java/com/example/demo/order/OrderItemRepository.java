package com.example.demo.order;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

// 주문 단건 또는 한 페이지 주문들의 상세를 한 번에 조회합니다.
public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {
    // 단건 주문 상세를 PK 순서로 조회합니다.
    List<OrderItem> findAllByOrderIdOrderByIdAsc(Long orderId);

    // 한 페이지에 속한 주문의 상세를 단일 조회로 가져옵니다.
    List<OrderItem> findAllByOrderIdInOrderByOrderIdAscIdAsc(Collection<Long> orderIds);
}
