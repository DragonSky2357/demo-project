# 주문 API 안내

## 데이터베이스 연결 전제

주문 코드는 제공된 `orders`, `order_items`, `products` 컬럼을 사용합니다. 엔티티가 특정 DB 스키마 이름을 하드코딩하지 않으므로 세 테이블은 애플리케이션의 현재 datasource가 선택한 스키마에 있어야 합니다.

현재 기본 설정은 `application.yml`의 `demo_project`입니다. DDL 출처인 `study` 스키마를 사용한다면 `DB_URL`을 해당 DB로 지정하고, 그 DB에도 애플리케이션이 사용하는 `users` 테이블이 있어야 합니다. `spring.jpa.hibernate.ddl-auto`는 `none`이므로 테이블을 자동 생성하지 않습니다.

필요한 테이블 구조는 사용자가 제공한 DDL 기준입니다. 주문 행의 상품 수량·가격은 `order_items`에 저장하고, 주문 시점 상품 단가는 `order_items.price`에 보존합니다. 상품 가격은 요청에서 받지 않고 DB의 `products.price`를 사용합니다.

## 인증과 소유권

모든 `/api/orders` 경로는 기존 Spring Security 설정에 따라 Bearer JWT가 필요합니다. JWT의 `sub`는 이메일 주소이며, 서버는 이메일로 `users` 행을 찾아 `orders.user_id`를 설정합니다. API 요청의 본문에서 `userId`를 받지 않으므로 클라이언트가 다른 사용자를 지정할 수 없습니다.

주문 조회, 수정, 취소는 `id`와 로그인한 사용자의 `user_id`를 함께 조건으로 처리합니다. 다른 사용자 주문 ID를 요청해도 주문이 없는 경우와 같은 `404` 응답을 반환합니다.

## API 목록

| Method | 경로 | 동작 |
| --- | --- | --- |
| `POST` | `/api/orders` | 주문 생성, 상품 재고 예약 |
| `GET` | `/api/orders/{id}` | 로그인 사용자 본인의 주문과 상세 조회 |
| `GET` | `/api/orders?page=0&size=20` | 본인 주문을 최신순 페이지 조회. `size`는 1–100 |
| `PUT` | `/api/orders/{id}` | 대기 중인 주문의 상세 항목 전체 교체 |
| `DELETE` | `/api/orders/{id}` | 대기 중인 주문 취소 및 재고 복구 |

### 주문 생성

```http
POST /api/orders
Authorization: Bearer <accessToken>
Content-Type: application/json

{
  "items": [
    { "productId": 1001, "quantity": 2 },
    { "productId": 1002, "quantity": 1 }
  ]
}
```

`items`는 1–100개여야 하며 상품 ID와 수량은 양수여야 합니다. 같은 상품 ID가 여러 번 오면 수량을 합산합니다. 사용자가 보낸 가격·총액·상태·사용자 ID는 받지 않습니다.

성공 시 `201 Created`와 새 주문의 `Location` 헤더를 반환합니다. 응답 예시는 다음과 같습니다.

```json
{
  "id": 131076,
  "userId": 42,
  "totalPrice": 35000.00,
  "status": "PENDING",
  "orderedAt": "2027-01-02T10:30:00",
  "items": [
    {
      "id": 223727,
      "productId": 1001,
      "quantity": 2,
      "unitPrice": 15000.00
    },
    {
      "id": 223728,
      "productId": 1002,
      "quantity": 1,
      "unitPrice": 5000.00
    }
  ]
}
```

ID와 금액은 예시 값입니다. `totalPrice`는 주문 상세에 저장하는 단가와 수량으로 계산합니다.

### 주문 수정

`PUT /api/orders/{id}`는 주문 상세 전체를 교체합니다. 요청 형식은 생성과 같으며, 상품별 단가는 수정 시점의 `products.price`로 다시 읽습니다. 수정 전 주문의 재고 예약을 되돌린 다음 새 상세의 수량을 예약하고, 총액과 상세 행을 같은 트랜잭션에서 갱신합니다.

### 주문 취소와 DELETE 의미

`DELETE /api/orders/{id}`는 DB 행을 물리 삭제하지 않고 `status`를 `CANCELLED`로 바꾸는 논리 취소입니다. 취소된 행과 주문 상세는 감사·이력 확인을 위해 유지하고, 예약했던 수량을 상품 재고에 돌려줍니다. 이미 취소된 주문을 다시 취소해도 재고를 중복 복구하지 않습니다.

현재 API는 `PENDING` 주문만 수정하거나 취소할 수 있습니다. `PAID` 주문 취소에는 결제 환불 절차가 필요하므로 이 API에서는 `409 Conflict`를 반환합니다. 결제 승인으로 `PAID`가 되는 API는 아직 구현하지 않았습니다.

## 재고와 금액 처리

- 주문 생성과 수정은 트랜잭션 안에서 상품 행을 `PESSIMISTIC_WRITE` 잠금으로 조회합니다. 재고 확인과 차감 사이에 다른 주문이 같은 재고를 동시에 가져가는 상황을 줄입니다.
- 재고가 부족하거나 주문 상태가 허용되지 않으면 전체 변경을 롤백하고 `409 Conflict`를 반환합니다.
- 주문 상세 가격은 `products.price`에서 가져와 `order_items.price`에 복사합니다. 이후 상품 가격이 바뀌어도 기존 주문 가격은 유지됩니다.
- `created_by`와 `updated_by`에는 이메일 길이 제한(`varchar(50)`)과 충돌하지 않도록 로그인 사용자의 숫자 ID 문자열을 저장합니다.
- 이 DDL에는 외래 키가 없습니다. 존재하지 않는 상품은 서비스에서 검사하지만, 운영 DB의 참조 무결성 정책이 필요하면 외래 키 추가를 별도로 검토하세요.

## 응답 오류

| 상태 | 대표 상황 |
| --- | --- |
| `400 Bad Request` | 잘못된 입력, 빈 상품 목록, 잘못된 페이지 값 |
| `401 Unauthorized` | Bearer JWT 누락, 만료 또는 검증 실패 |
| `404 Not Found` | 상품이나 본인 소유 주문을 찾지 못함 |
| `409 Conflict` | 재고 부족, 대기 상태가 아닌 주문 수정·취소 |
| `422 Unprocessable Entity` | `decimal(12,2)` 주문 총액 범위 초과 |

## 구현 위치

- API: `src/main/java/com/example/demo/order/OrderController.java`
- 트랜잭션·재고·소유권 처리: `src/main/java/com/example/demo/order/OrderService.java`
- 주문 및 상세 엔티티: `OrderEntity.java`, `OrderItem.java`
- 상품 재고 잠금: `src/main/java/com/example/demo/product/ProductRepository.java`
