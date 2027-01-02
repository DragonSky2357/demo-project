package com.example.demo.product;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ProductRepository extends JpaRepository<Product, Long> {
    // 동시 주문이 같은 재고를 중복 예약하지 않도록 필요한 상품 행을 잠금 조회합니다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select product from Product product where product.id in :ids order by product.id")
    // ID 정렬을 고정해 여러 상품을 함께 잠글 때 교착 가능성을 낮춥니다.
    List<Product> lockAllByIds(@Param("ids") Collection<Long> ids);
}
