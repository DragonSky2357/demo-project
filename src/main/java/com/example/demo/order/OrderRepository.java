package com.example.demo.order;

import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

// 사용자 소유 조건을 조회 메서드에 포함해 다른 사용자의 주문을 숨깁니다.
public interface OrderRepository extends JpaRepository<OrderEntity, Long> {
    // 단건 조회도 주문 ID와 소유자 ID를 함께 조건으로 사용합니다.
    Optional<OrderEntity> findByIdAndUserId(Long id, Long userId);

    // 페이지 조회 결과를 로그인 사용자의 주문으로 제한합니다.
    Page<OrderEntity> findAllByUserId(Long userId, Pageable pageable);

    // 수정·취소가 동시에 실행되지 않도록 주문 행을 먼저 잠급니다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select orderEntity from OrderEntity orderEntity where orderEntity.id = :orderId and orderEntity.userId = :userId")
    // 대상 사용자 소유 주문만 잠금 조회해 수정·취소 경쟁을 직렬화합니다.
    Optional<OrderEntity> lockByIdAndUserId(@Param("orderId") Long orderId, @Param("userId") Long userId);
}
