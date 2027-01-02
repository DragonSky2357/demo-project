package com.example.demo.order;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

// 주문 생성과 수정에 공통으로 사용하는 전체 상세 교체 요청입니다.
public record OrderRequest(
        // 주문에 포함할 상품 상세이며 빈 목록과 100개 초과, 잘못된 요소를 거부합니다.
        @NotEmpty @Size(max = 100) List<@NotNull @Valid OrderItemRequest> items) {
}
