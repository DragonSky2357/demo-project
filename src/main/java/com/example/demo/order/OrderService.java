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
public class OrderService {
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_ORDER_LINES = 100;
    private static final int ORDER_TOTAL_PRECISION = 12;
    private static final int PRODUCT_PRICE_SCALE = 2;

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;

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
    public OrderResponse create(String email, OrderRequest request) {
        Long userId = findUserId(email);
        Map<Long, Integer> quantities = requestedQuantities(request);
        Map<Long, Product> products = lockProducts(quantities.keySet());
        Map<Long, Integer> newStocks = calculateNewStocks(quantities, products, Map.of());
        BigDecimal totalPrice = calculateTotal(quantities, products);

        LocalDateTime now = LocalDateTime.now();
        String actor = userId.toString();
        applyStockChanges(products, newStocks, actor, now);

        OrderEntity order = orderRepository.save(new OrderEntity(userId, totalPrice, actor, now));
        List<OrderItem> items = newOrderItems(order.getId(), quantities, products, actor, now);
        orderItemRepository.saveAll(items);
        return toResponse(order, items);
    }

    public OrderResponse get(String email, Long orderId) {
        Long userId = findUserId(email);
        OrderEntity order = orderRepository.findByIdAndUserId(orderId, userId)
                .orElseThrow(() -> notFound("주문을 찾을 수 없습니다."));
        List<OrderItem> items = orderItemRepository.findAllByOrderIdOrderByIdAsc(orderId);
        return toResponse(order, items);
    }

    public OrderPageResponse getAll(String email, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "page는 0 이상, size는 1 이상 100 이하여야 합니다.");
        }

        Long userId = findUserId(email);
        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(Sort.Order.desc("orderedAt"), Sort.Order.desc("id")));
        Page<OrderEntity> orders = orderRepository.findAllByUserId(userId, pageable);
        if (orders.isEmpty()) {
            return new OrderPageResponse(
                    List.of(), page, size, orders.getTotalElements(), orders.getTotalPages());
        }

        List<Long> orderIds = orders.getContent().stream().map(OrderEntity::getId).toList();
        Map<Long, List<OrderItem>> itemsByOrderId = new HashMap<>();
        for (OrderItem item : orderItemRepository.findAllByOrderIdInOrderByOrderIdAscIdAsc(orderIds)) {
            itemsByOrderId.computeIfAbsent(item.getOrderId(), ignored -> new ArrayList<>()).add(item);
        }

        List<OrderResponse> content = orders.getContent().stream()
                .map(order -> toResponse(order, itemsByOrderId.getOrDefault(order.getId(), List.of())))
                .toList();
        return new OrderPageResponse(content, page, size, orders.getTotalElements(), orders.getTotalPages());
    }

    @Transactional
    public OrderResponse replaceItems(String email, Long orderId, OrderRequest request) {
        Long userId = findUserId(email);
        OrderEntity order = orderRepository.lockByIdAndUserId(orderId, userId)
                .orElseThrow(() -> notFound("주문을 찾을 수 없습니다."));
        requirePending(order);

        Map<Long, Integer> requested = requestedQuantities(request);
        List<OrderItem> previousItems = orderItemRepository.findAllByOrderIdOrderByIdAsc(orderId);
        Map<Long, Long> returnedStock = quantitiesByProduct(previousItems);
        Set<Long> productIds = new LinkedHashSet<>(returnedStock.keySet());
        productIds.addAll(requested.keySet());

        Map<Long, Product> products = lockProducts(productIds);
        Map<Long, Integer> newStocks = calculateNewStocks(requested, products, returnedStock);
        BigDecimal totalPrice = calculateTotal(requested, products);

        LocalDateTime now = LocalDateTime.now();
        String actor = userId.toString();
        applyStockChanges(products, newStocks, actor, now);
        orderItemRepository.deleteAll(previousItems);
        order.replaceItems(totalPrice, actor, now);

        List<OrderItem> replacementItems = newOrderItems(orderId, requested, products, actor, now);
        orderItemRepository.saveAll(replacementItems);
        return toResponse(order, replacementItems);
    }

    @Transactional
    public void cancel(String email, Long orderId) {
        Long userId = findUserId(email);
        OrderEntity order = orderRepository.lockByIdAndUserId(orderId, userId)
                .orElseThrow(() -> notFound("주문을 찾을 수 없습니다."));
        if (order.getStatus() == OrderStatus.CANCELLED) {
            return;
        }
        requirePending(order);

        List<OrderItem> items = orderItemRepository.findAllByOrderIdOrderByIdAsc(orderId);
        Map<Long, Long> returnedStock = quantitiesByProduct(items);
        Map<Long, Product> products = lockProducts(returnedStock.keySet());
        Map<Long, Integer> newStocks = calculateNewStocks(Map.of(), products, returnedStock);

        LocalDateTime now = LocalDateTime.now();
        String actor = userId.toString();
        applyStockChanges(products, newStocks, actor, now);
        order.cancel(actor, now);
    }

    private Long findUserId(String email) {
        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> notFound("사용자를 찾을 수 없습니다."));
        return user.getId();
    }

    private Map<Long, Integer> requestedQuantities(OrderRequest request) {
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "주문 상품을 한 개 이상 입력해야 합니다.");
        }
        if (request.items().size() > MAX_ORDER_LINES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "한 주문에는 상품 항목을 100개까지 입력할 수 있습니다.");
        }

        Map<Long, Integer> quantities = new LinkedHashMap<>();
        for (OrderItemRequest item : request.items()) {
            if (item == null || item.productId() == null || item.productId() < 1
                    || item.quantity() == null || item.quantity() < 1) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "상품 ID와 주문 수량은 양수여야 합니다.");
            }
            try {
                quantities.merge(
                        item.productId(),
                        item.quantity(),
                        (existing, added) -> Math.addExact(existing, added));
            } catch (ArithmeticException exception) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "상품별 주문 수량이 허용 범위를 초과했습니다.");
            }
        }
        return quantities;
    }

    private Map<Long, Product> lockProducts(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }

        List<Long> orderedIds = ids.stream().distinct().sorted().toList();
        List<Product> lockedProducts = productRepository.lockAllByIds(orderedIds);
        if (lockedProducts.size() != orderedIds.size()) {
            throw notFound("상품을 찾을 수 없습니다.");
        }
        Map<Long, Product> productsById = new HashMap<>();
        lockedProducts.forEach(product -> productsById.put(product.getId(), product));
        return productsById;
    }

    private Map<Long, Integer> calculateNewStocks(
            Map<Long, Integer> requested,
            Map<Long, Product> products,
            Map<Long, Long> returnedStock) {
        Map<Long, Integer> newStocks = new HashMap<>();
        for (Product product : products.values()) {
            long available = (long) product.getStock() + returnedStock.getOrDefault(product.getId(), 0L);
            int requestedQuantity = requested.getOrDefault(product.getId(), 0);
            if (available < 0 || available > Integer.MAX_VALUE) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "상품 재고를 안전하게 갱신할 수 없습니다.");
            }
            if (requestedQuantity > available) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "상품 재고가 부족합니다.");
            }
            newStocks.put(product.getId(), (int) available - requestedQuantity);
        }
        return newStocks;
    }

    private BigDecimal calculateTotal(Map<Long, Integer> quantities, Map<Long, Product> products) {
        BigDecimal total = BigDecimal.ZERO.setScale(PRODUCT_PRICE_SCALE);
        for (Map.Entry<Long, Integer> requested : quantities.entrySet()) {
            Product product = products.get(requested.getKey());
            BigDecimal price = product.getPrice();
            if (price == null || price.signum() < 0 || price.scale() > PRODUCT_PRICE_SCALE) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "상품 가격을 확인할 수 없습니다.");
            }
            total = total.add(price.multiply(BigDecimal.valueOf(requested.getValue())));
            if (total.precision() > ORDER_TOTAL_PRECISION) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "주문 총액이 허용 범위를 초과했습니다.");
            }
        }
        return total;
    }

    private Map<Long, Long> quantitiesByProduct(List<OrderItem> items) {
        Map<Long, Long> quantities = new HashMap<>();
        for (OrderItem item : items) {
            quantities.merge(item.getProductId(), (long) item.getQuantity(), Long::sum);
        }
        return quantities;
    }

    private void applyStockChanges(
            Map<Long, Product> products,
            Map<Long, Integer> newStocks,
            String actor,
            LocalDateTime now) {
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
        if (order.getStatus() != OrderStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "대기 중인 주문만 수정하거나 취소할 수 있습니다.");
        }
    }

    private ResponseStatusException notFound(String message) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }
}
