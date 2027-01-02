package com.example.demo.order;

import com.example.demo.security.LoginUser;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
// JWT subject의 이메일을 서비스에 전달해 주문을 로그인 사용자에게 귀속시킵니다.
public class OrderController {
    // 주문 규칙은 서비스에 위임하고 컨트롤러는 HTTP 요청과 응답을 연결합니다.
    private final OrderService orderService;

    // Spring이 주문 서비스 구현을 주입합니다.
    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    // 상품 가격과 총액은 요청값을 사용하지 않고 서비스에서 DB 기준으로 계산합니다.
    public ResponseEntity<OrderResponse> create(
            @AuthenticationPrincipal LoginUser loginUser,
            @Valid @RequestBody OrderRequest request) {
        // principal 이메일은 서비스에서 users.id로 변환됩니다.
        OrderResponse created = orderService.create(loginUser.email(), request);
        // 생성된 주문의 조회 경로를 Location 헤더에 알립니다.
        return ResponseEntity.created(URI.create("/api/orders/" + created.id())).body(created);
    }

    @GetMapping("/{id}")
    // 서비스에서 주문 ID와 로그인 사용자 ID를 함께 조회해 소유권을 확인합니다.
    public OrderResponse get(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id) {
        // 소유권 확인과 상세 조회는 서비스 트랜잭션에서 처리합니다.
        return orderService.get(loginUser.email(), id);
    }

    @GetMapping
    // 큰 주문 목록 응답을 피하도록 페이지 단위로 조회합니다.
    public OrderPageResponse getAll(
            @AuthenticationPrincipal LoginUser loginUser,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        // 기본 페이지와 크기는 서비스에서도 다시 범위 검증합니다.
        return orderService.getAll(loginUser.email(), page, size);
    }

    @PutMapping("/{id}")
    // 대기 중 주문의 상품 상세 전체를 교체합니다.
    public OrderResponse replaceItems(
            @AuthenticationPrincipal LoginUser loginUser,
            @PathVariable Long id,
            @Valid @RequestBody OrderRequest request) {
        // PUT 요청의 상세 목록 전체를 서비스에서 교체합니다.
        return orderService.replaceItems(loginUser.email(), id, request);
    }

    @DeleteMapping("/{id}")
    // 실제 행 삭제 대신 취소 상태로 바꾸고 예약 재고를 복구합니다.
    public ResponseEntity<Void> cancel(@AuthenticationPrincipal LoginUser loginUser, @PathVariable Long id) {
        // 취소 처리 뒤에는 본문이 없는 204 응답을 반환합니다.
        orderService.cancel(loginUser.email(), id);
        return ResponseEntity.noContent().build();
    }
}
