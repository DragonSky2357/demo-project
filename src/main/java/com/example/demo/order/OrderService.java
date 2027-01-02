package com.example.demo.order;

import com.example.demo.product.Product;
import com.example.demo.product.ProductRepository;
import com.example.demo.user.User;
import com.example.demo.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional(readOnly = true)
// 주문 소유권, 가격 스냅샷, 재고 변경을 한 트랜잭션 경계에서 처리합니다.
public class OrderService {
    // 목록 조회에서 허용하는 최대 페이지 크기입니다.
    private static final int MAX_PAGE_SIZE = 100;
    // 한 주문 요청에서 처리하는 상세 항목 수를 제한합니다.
    private static final int MAX_ORDER_LINES = 100;
    // orders.total_price의 decimal(12,2) 정밀도입니다.
    private static final int ORDER_TOTAL_PRECISION = 12;
    // products.price와 order_items.price의 소수 자릿수입니다.
    private static final int PRODUCT_PRICE_SCALE = 2;

    // 주문 헤더를 저장하고 소유자 조건으로 조회합니다.
    private final OrderRepository orderRepository;
    // 주문별 상품 상세를 저장하고 조회합니다.
    private final OrderItemRepository orderItemRepository;
    // 상품 가격 조회와 재고 잠금·수정을 담당합니다.
    private final ProductRepository productRepository;
    // JWT 이메일을 orders.user_id로 바꾸기 위해 사용합니다.
    private final UserRepository userRepository;

    // 각 저장소를 주입해 주문 규칙을 한 서비스에서 조정합니다.
    public OrderService(
            OrderRepository orderRepository,
            OrderItemRepository orderItemRepository,
            ProductRepository productRepository,
            UserRepository userRepository) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.productRepository = productRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    // 상품 재고를 잠그고 확인한 뒤 주문과 상세를 저장합니다. 실패하면 재고 변경도 롤백됩니다.
    public OrderResponse create(String email, OrderRequest request) {
        // 주문 소유자는 요청 본문이 아니라 인증된 이메일에서 결정합니다.
        Long userId = findUserId(email);
        // 요청 상세를 검증하고 중복 상품 ID를 합칩니다.
        Map<Long, Integer> quantities = requestedQuantities(request);
        // 상품 가격과 재고를 잠금 상태로 읽습니다.
        Map<Long, Product> products = lockProducts(quantities.keySet());
        // 모든 상품의 재고가 충분한지 먼저 계산해 실패 시 부분 변경을 막습니다.
        Map<Long, Integer> newStocks = calculateNewStocks(quantities, products, Map.of());
        // DB 상품 가격과 요청 수량으로 총액을 계산합니다.
        BigDecimal totalPrice = calculateTotal(quantities, products);

        // 헤더, 상세, 재고 감사 컬럼에 같은 변경 시각을 기록합니다.
        LocalDateTime now = LocalDateTime.now();
        // audit 컬럼 길이에 맞춰 사용자 ID 문자열을 기록자로 사용합니다.
        String actor = userId.toString();
        applyStockChanges(products, newStocks, actor, now);

        // 먼저 주문 헤더를 저장해 생성된 주문 ID를 얻습니다.
        OrderEntity order = orderRepository.save(new OrderEntity(userId, totalPrice, actor, now));
        // 헤더 ID와 주문 시점 단가를 포함한 상세 행을 저장합니다.
        List<OrderItem> items = newOrderItems(order.getId(), quantities, products, actor, now);
        orderItemRepository.saveAll(items);
        // 저장된 헤더와 상세를 한 응답으로 변환합니다.
        return toResponse(order, items);
    }

    // 주문과 상세를 로그인 사용자의 소유 범위 안에서 조회합니다.
    public OrderResponse get(String email, Long orderId) {
        // 이메일에서 내부 사용자 ID를 얻습니다.
        Long userId = findUserId(email);
        // ID와 소유자 ID를 함께 조회해 타 사용자 주문 접근을 차단합니다.
        OrderEntity order = orderRepository.findByIdAndUserId(orderId, userId)
                .orElseThrow(() -> notFound("주문을 찾을 수 없습니다."));
        // 헤더가 소유자 검증을 통과한 뒤에만 상세를 읽습니다.
        List<OrderItem> items = orderItemRepository.findAllByOrderIdOrderByIdAsc(orderId);
        return toResponse(order, items);
    }

    // 페이지에 포함된 주문 상세도 한 번에 읽어 주문별 추가 조회를 줄입니다.
    public OrderPageResponse getAll(String email, int page, int size) {
        // 잘못된 페이지 번호와 과도한 요청 크기를 DB 조회 전에 거절합니다.
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "page는 0 이상, size는 1 이상 100 이하여야 합니다.");
        }

        // 목록도 현재 사용자의 주문만 대상으로 합니다.
        Long userId = findUserId(email);
        // 최신 주문부터 읽고 ID로 동률 순서를 고정합니다.
        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Order.desc("orderedAt"), Sort.Order.desc("id")));
        Page<OrderEntity> orders = orderRepository.findAllByUserId(userId, pageable);
        if (orders.isEmpty()) {
            // 요청 페이지가 비어 있어도 전체 개수와 페이지 수는 유지합니다.
            return new OrderPageResponse(
                    List.of(), page, size, orders.getTotalElements(), orders.getTotalPages());
        }

        // 현재 페이지의 주문 ID만 뽑아 상세를 한 번에 조회합니다.
        List<Long> orderIds = orders.getContent().stream().map(OrderEntity::getId).toList();
        Map<Long, List<OrderItem>> itemsByOrderId = new HashMap<>();
        // 상세 행을 주문 ID 기준으로 묶어 응답에 다시 연결합니다.
        for (OrderItem item : orderItemRepository.findAllByOrderIdInOrderByOrderIdAscIdAsc(orderIds)) {
            itemsByOrderId.computeIfAbsent(item.getOrderId(), ignored -> new ArrayList<>()).add(item);
        }

        List<OrderResponse> content = orders.getContent().stream()
                .map(order -> toResponse(order, itemsByOrderId.getOrDefault(order.getId(), List.of())))
                .toList();
        return new OrderPageResponse(content, page, size, orders.getTotalElements(), orders.getTotalPages());
    }

    @Transactional
    // PUT은 전체 교체로 처리합니다. 기존 예약을 돌려놓은 뒤 새 수량을 예약합니다.
    public OrderResponse replaceItems(String email, Long orderId, OrderRequest request) {
        // 소유자 검사와 행 잠금을 같이 수행해 중복 수정 경쟁을 막습니다.
        Long userId = findUserId(email);
        OrderEntity order = orderRepository.lockByIdAndUserId(orderId, userId)
                .orElseThrow(() -> notFound("주문을 찾을 수 없습니다."));
        requirePending(order);

        // 새 요청을 검증하고 현재 상세를 읽어 반환할 기존 재고를 계산합니다.
        Map<Long, Integer> requested = requestedQuantities(request);
        List<OrderItem> previousItems = orderItemRepository.findAllByOrderIdOrderByIdAsc(orderId);
        Map<Long, Long> returnedStock = quantitiesByProduct(previousItems);
        // 기존 상품과 새 상품 모두 잠가 재고 복구와 차감을 한 번에 처리합니다.
        Set<Long> productIds = new LinkedHashSet<>(returnedStock.keySet());
        productIds.addAll(requested.keySet());

        Map<Long, Product> products = lockProducts(productIds);
        Map<Long, Integer> newStocks = calculateNewStocks(requested, products, returnedStock);
        BigDecimal totalPrice = calculateTotal(requested, products);

        // 사전 검증을 마친 뒤에만 상품 재고와 주문 상세를 변경합니다.
        LocalDateTime now = LocalDateTime.now();
        // 변경 감사 컬럼과 재고 변경에 같은 사용자 ID를 기록합니다.
        String actor = userId.toString();
        applyStockChanges(products, newStocks, actor, now);
        orderItemRepository.deleteAll(previousItems);
        order.replaceItems(totalPrice, actor, now);

        List<OrderItem> replacementItems = newOrderItems(orderId, requested, products, actor, now);
        orderItemRepository.saveAll(replacementItems);
        return toResponse(order, replacementItems);
    }

    @Transactional
    // PENDING 주문만 취소할 수 있으며, 이미 취소된 주문은 재고를 다시 더하지 않습니다.
    public void cancel(String email, Long orderId) {
        // 주문 행을 잠그고 소유자를 확인해 다른 요청과 상태 변경이 겹치지 않게 합니다.
        Long userId = findUserId(email);
        OrderEntity order = orderRepository.lockByIdAndUserId(orderId, userId)
                .orElseThrow(() -> notFound("주문을 찾을 수 없습니다."));
        if (order.getStatus() == OrderStatus.CANCELLED) {
            // 취소 요청 재시도에 재고 복구가 중복 적용되지 않도록 종료합니다.
            return;
        }
        requirePending(order);

        List<OrderItem> items = orderItemRepository.findAllByOrderIdOrderByIdAsc(orderId);
        // 저장된 주문 수량만큼 상품별 재고를 복구할 준비를 합니다.
        Map<Long, Long> returnedStock = quantitiesByProduct(items);
        Map<Long, Product> products = lockProducts(returnedStock.keySet());
        Map<Long, Integer> newStocks = calculateNewStocks(Map.of(), products, returnedStock);

        LocalDateTime now = LocalDateTime.now();
        // 취소자와 변경 시각을 상품 및 주문 감사 컬럼에 함께 기록합니다.
        String actor = userId.toString();
        // 재고 복구와 주문 상태 변경이 같은 트랜잭션에서 함께 커밋됩니다.
        applyStockChanges(products, newStocks, actor, now);
        order.cancel(actor, now);
    }

    private Long findUserId(String email) {
        // JWT subject는 이메일이므로 내부 주문 테이블이 쓰는 숫자 사용자 ID로 변환합니다.
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> notFound("사용자를 찾을 수 없습니다."));
        return user.getId();
    }

    private Map<Long, Integer> requestedQuantities(OrderRequest request) {
        // 컨트롤러 검증 외에도 서비스 호출 경계에서 빈 요청과 항목 수를 검사합니다.
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "주문 상품을 한 개 이상 입력해야 합니다.");
        }
        if (request.items().size() > MAX_ORDER_LINES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "한 주문에는 상품 항목을 100개까지 입력할 수 있습니다.");
        }

        // 같은 상품이 여러 번 전달되면 한 줄로 합쳐 재고 검사를 일관되게 합니다.
        Map<Long, Integer> quantities = new LinkedHashMap<>();
        for (OrderItemRequest item : request.items()) {
            if (item == null || item.productId() == null || item.productId() < 1
                    || item.quantity() == null || item.quantity() < 1) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "상품 ID와 주문 수량은 양수여야 합니다.");
            }
            // 같은 상품이 반복되면 수량을 더하되 int 범위 초과를 감지합니다.
            try {
                quantities.merge(
                        item.productId(),
                        item.quantity(),
                        (existing, added) -> Math.addExact(existing, added));
            } catch (ArithmeticException exception) {
                // 합산 수량이 int 범위를 넘으면 저장 전에 요청을 거절합니다.
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "상품별 주문 수량이 허용 범위를 초과했습니다.");
            }
        }
        return quantities;
    }

    private Map<Long, Product> lockProducts(Collection<Long> ids) {
        if (ids.isEmpty()) {
            // 취소 주문에 상세가 없을 때는 빈 결과를 그대로 반환합니다.
            return Map.of();
        }

        // 항상 상품 ID 순서로 잠가 여러 상품 주문 간 교착 가능성을 줄입니다.
        List<Long> orderedIds = ids.stream().distinct().sorted().toList();
        // 저장소 쿼리가 행 잠금을 얻으므로 이후 재고 계산이 동시 요청과 경합하지 않습니다.
        List<Product> lockedProducts = productRepository.lockAllByIds(orderedIds);
        if (lockedProducts.size() != orderedIds.size()) {
            throw notFound("상품을 찾을 수 없습니다.");
        }
        // 이후 계산에서 상품 ID로 빠르게 가격과 재고를 찾습니다.
        Map<Long, Product> productsById = new HashMap<>();
        lockedProducts.forEach(product -> productsById.put(product.getId(), product));
        return productsById;
    }

    private Map<Long, Integer> calculateNewStocks(
            Map<Long, Integer> requested,
            Map<Long, Product> products,
            Map<Long, Long> returnedStock) {
        // 수정 때는 기존 주문 수량을 먼저 되돌린 재고를 기준으로 새 예약 가능 여부를 검사합니다.
        Map<Long, Integer> newStocks = new HashMap<>();
        for (Product product : products.values()) {
            // 기존 주문 수량은 반환할 재고로 더한 뒤 새 요청 수량을 차감합니다.
            long available = (long) product.getStock() + returnedStock.getOrDefault(product.getId(), 0L);
            int requestedQuantity = requested.getOrDefault(product.getId(), 0);
            if (available < 0 || available > Integer.MAX_VALUE) {
                // DB int 재고 범위를 벗어나는 복구·차감 결과는 저장하지 않습니다.
                throw new ResponseStatusException(HttpStatus.CONFLICT, "상품 재고를 안전하게 갱신할 수 없습니다.");
            }
            if (requestedQuantity > available) {
                // 재고 부족이면 트랜잭션을 중단해 주문과 재고를 모두 롤백합니다.
                throw new ResponseStatusException(HttpStatus.CONFLICT, "상품 재고가 부족합니다.");
            }
            // 모든 검사를 통과한 최종 재고만 보관하고 다음 단계에서 적용합니다.
            newStocks.put(product.getId(), (int) available - requestedQuantity);
        }
        return newStocks;
    }

    private BigDecimal calculateTotal(Map<Long, Integer> quantities, Map<Long, Product> products) {
        // 클라이언트가 보낸 가격을 받지 않고 잠금 조회된 상품의 현재 가격만 사용합니다.
        BigDecimal total = BigDecimal.ZERO.setScale(PRODUCT_PRICE_SCALE);
        for (Map.Entry<Long, Integer> requested : quantities.entrySet()) {
            // 상품별 단가에 수량을 곱해 DECIMAL 총액 정밀도를 검사합니다.
            Product product = products.get(requested.getKey());
            BigDecimal price = product.getPrice();
            if (price == null || price.signum() < 0 || price.scale() > PRODUCT_PRICE_SCALE) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "상품 가격을 확인할 수 없습니다.");
            }
            total = total.add(price.multiply(BigDecimal.valueOf(requested.getValue())));
            if (total.precision() > ORDER_TOTAL_PRECISION) {
                // DECIMAL(12,2)에 저장할 수 없는 총액은 DB 오류 전에 응답으로 거절합니다.
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "주문 총액이 허용 범위를 초과했습니다.");
            }
        }
        return total;
    }

    private Map<Long, Long> quantitiesByProduct(List<OrderItem> items) {
        // 취소와 수정에서 상품별로 복구할 기존 예약 수량을 계산합니다.
        Map<Long, Long> quantities = new HashMap<>();
        for (OrderItem item : items) {
            // 같은 상품 상세가 여러 행이어도 복구 수량은 합산합니다.
            quantities.merge(item.getProductId(), (long) item.getQuantity(), Long::sum);
        }
        return quantities;
    }

    private void applyStockChanges(
            Map<Long, Product> products,
            Map<Long, Integer> newStocks,
            String actor,
            LocalDateTime now) {
        // 사전 계산과 재고 검증이 끝난 값만 적용합니다.
        for (Map.Entry<Long, Integer> entry : newStocks.entrySet()) {
            Product product = products.get(entry.getKey());
            if (product.getStock() != entry.getValue()) {
                product.changeStock(entry.getValue(), actor, now);
            }
        }
    }

    private List<OrderItem> newOrderItems(
            Long orderId,
            Map<Long, Integer> quantities,
            Map<Long, Product> products,
            String actor,
            LocalDateTime now) {
        // 주문 당시 단가를 상세 행에 복사해 이후 상품 가격 변경과 분리합니다.
        List<OrderItem> items = new ArrayList<>();
        for (Map.Entry<Long, Integer> requested : quantities.entrySet()) {
            Product product = products.get(requested.getKey());
            items.add(new OrderItem(
                    orderId,
                    product.getId(),
                    requested.getValue(),
                    product.getPrice(),
                    actor,
                    now));
        }
        return items;
    }

    private OrderResponse toResponse(OrderEntity order, List<OrderItem> items) {
        // 엔티티를 API 응답 DTO로 바꿔 persistence 객체를 직접 노출하지 않습니다.
        List<OrderResponse.Item> responseItems = items.stream()
                .map(item -> new OrderResponse.Item(item.getId(), item.getProductId(), item.getQuantity(), item.getPrice()))
                .toList();
        return new OrderResponse(
                order.getId(),
                order.getUserId(),
                order.getTotalPrice(),
                order.getStatus(),
                order.getOrderedAt(),
                responseItems);
    }

    private void requirePending(OrderEntity order) {
        // 결제 완료 주문은 환불 흐름 없이 일반 수정이나 취소로 바꾸지 않습니다.
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "대기 중인 주문만 수정하거나 취소할 수 있습니다.");
        }
    }

    private ResponseStatusException notFound(String message) {
        // 소유하지 않은 주문도 같은 404로 처리해 주문 존재 여부 노출을 줄입니다.
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }
}
