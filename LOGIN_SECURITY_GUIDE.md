# 로그인과 Spring Security 동작 안내

이 문서는 현재 `demo-project` 코드에서 로그인과 JWT 인증이 어떻게 연결되는지 설명합니다. Spring Security가 담당하는 **인증**과 애플리케이션이 담당해야 하는 **권한 검사**도 구분해서 다룹니다.

## 먼저 보는 흐름

```mermaid
sequenceDiagram
    autonumber
    actor Client as 클라이언트
    participant Controller as AuthController
    participant Service as AuthService
    participant Manager as AuthenticationManager
    participant Provider as DaoAuthenticationProvider
    participant Details as UserDetailsService
    participant DB as UserRepository / DB
    participant Encoder as PasswordEncoder
    participant JWT as JwtEncoder

    Client->>Controller: POST /api/auth/login (email, password)
    Controller->>Service: login(LoginRequest)
    Service->>Manager: authenticate(email, password)
    Manager->>Provider: 인증 요청 전달
    Provider->>Details: loadUserByUsername(email)
    Details->>DB: findByEmail(email)
    DB-->>Details: 사용자와 저장된 BCrypt 해시
    Details-->>Provider: UserDetails(email, hash, ROLE_USER)
    Provider->>Encoder: matches(입력 비밀번호, 저장 해시)
    Encoder-->>Provider: 일치 여부
    Provider-->>Manager: 인증된 Authentication
    Manager-->>Service: 인증된 사용자와 권한
    Service->>JWT: iss, sub, roles, iat, exp를 HS256 서명
    JWT-->>Service: 서명된 JWT
    Service-->>Controller: LoginResponse
    Controller-->>Client: accessToken, tokenType, expiresIn
```

## 구성 요소별 역할

| 구성 요소 | 이 프로젝트에서 하는 일 | 소스 |
| --- | --- | --- |
| `SecurityFilterChain` | 공개 경로, 보호 경로, 세션 정책, JWT 필터를 설정합니다. | [`SecurityConfig.java`](src/main/java/com/example/demo/security/SecurityConfig.java#L62) |
| `UserDetailsService` | 이메일로 DB 사용자를 찾고 Spring Security가 쓸 사용자 정보와 `ROLE_USER` 권한을 만듭니다. | [`SecurityConfig.java`](src/main/java/com/example/demo/security/SecurityConfig.java#L37) |
| `DaoAuthenticationProvider` | `UserDetailsService`가 반환한 해시와 요청 비밀번호를 `PasswordEncoder`로 검증합니다. | [`SecurityConfig.java`](src/main/java/com/example/demo/security/SecurityConfig.java#L48) |
| `AuthenticationManager` | 로그인 인증 요청을 적절한 `AuthenticationProvider`에 전달합니다. | [`SecurityConfig.java`](src/main/java/com/example/demo/security/SecurityConfig.java#L57) |
| `PasswordEncoder` | 가입 시 비밀번호 해시를 만들고 로그인 때 입력값과 해시를 비교합니다. | [`PasswordConfig.java`](src/main/java/com/example/demo/user/PasswordConfig.java#L8) |
| `JwtEncoder` / `JwtDecoder` | 로그인 성공 시 JWT를 서명하고, 이후 요청에서 토큰을 검증합니다. | [`SecurityConfig.java`](src/main/java/com/example/demo/security/SecurityConfig.java#L90) |
| `JwtAuthenticationConverter` | JWT의 `roles` 클레임을 Spring Security 권한으로 바꿉니다. | [`SecurityConfig.java`](src/main/java/com/example/demo/security/SecurityConfig.java#L80) |

## 로그인 요청 처리

### 1. 요청 경로와 입력 검증

로그인 API는 `POST /api/auth/login`입니다. `AuthController.login()`이 JSON 본문을 `LoginRequest`로 받고 `@Valid`로 검증합니다.

- 이메일은 비어 있지 않고 이메일 형식이어야 하며 최대 255자입니다.
- 비밀번호는 비어 있지 않고 최대 72자입니다.
- 형식 검증에 실패하면 인증 전에 요청이 거절됩니다.

관련 코드: [`AuthController.java`](src/main/java/com/example/demo/auth/AuthController.java#L32), [`LoginRequest.java`](src/main/java/com/example/demo/auth/LoginRequest.java#L7)

### 2. Spring Security에 이메일과 비밀번호 전달

`AuthService.login()`은 다음과 같이 `UsernamePasswordAuthenticationToken`을 만들어 `AuthenticationManager.authenticate()`에 넘깁니다.

```java
new UsernamePasswordAuthenticationToken(request.email(), request.password())
```

이 객체는 이 시점에는 인증되지 않은 자격 증명 묶음입니다. Spring Security가 DB 조회와 비밀번호 확인을 수행한 뒤 인증된 `Authentication`을 돌려줍니다.

관련 코드: [`AuthService.java`](src/main/java/com/example/demo/auth/AuthService.java#L33)

### 3. 이메일로 계정 조회와 BCrypt 비교

`DaoAuthenticationProvider`는 이메일을 사용자명으로 취급합니다. 프로젝트의 `UserDetailsService`는 `UserRepository.findByEmail(email)`로 계정을 찾고, 저장된 비밀번호 해시와 `ROLE_USER`를 `UserDetails`에 넣습니다.

`PasswordConfig`는 `BCryptPasswordEncoder`를 빈으로 제공합니다. 가입 처리인 `UserService.create()`는 평문 비밀번호를 `encode()`하여 해시만 DB에 저장합니다. 로그인에서는 입력 비밀번호를 같은 `PasswordEncoder`로 저장된 해시와 비교합니다. 저장된 해시를 평문으로 되돌리는 과정은 없습니다.

관련 코드: [`SecurityConfig.java`](src/main/java/com/example/demo/security/SecurityConfig.java#L37), [`PasswordConfig.java`](src/main/java/com/example/demo/user/PasswordConfig.java#L11), [`UserService.java`](src/main/java/com/example/demo/user/UserService.java#L22)

사용자를 찾지 못했거나 비밀번호가 맞지 않으면 Spring Security 인증 예외가 발생합니다. `AuthService`는 이를 `401 Unauthorized`와 공통 오류 메시지로 바꿔 두 경우를 같은 형태로 응답합니다.

### 4. 로그인 성공 시 JWT 발급

인증에 성공하면 `AuthService`는 다음 클레임을 구성합니다.

| JWT 클레임 | 현재 값의 의미 |
| --- | --- |
| `iss` | 발급자: `demo-project` |
| `sub` | 인증된 이메일 주소 |
| `iat` | 발급 시각 |
| `exp` | 만료 시각. 현재 기본 수명은 3,600초입니다. |
| `roles` | 인증 결과의 권한 목록. 현재 가입 사용자는 `ROLE_USER`입니다. |

`JwtEncoder`는 `HS256`으로 토큰을 서명합니다. 응답 DTO는 토큰 문자열, `Bearer` 타입, 만료 시간(초)을 반환합니다.

관련 코드: [`AuthService.java`](src/main/java/com/example/demo/auth/AuthService.java#L44), [`LoginResponse.java`](src/main/java/com/example/demo/auth/LoginResponse.java#L3), [`application.yml`](src/main/resources/application.yml#L18)

JWT는 서명된 토큰이지 암호화된 토큰이 아닙니다. `sub`와 역할 같은 페이로드는 토큰을 가진 쪽에서 읽을 수 있으므로 비밀번호, 비밀키, 민감한 개인정보를 클레임에 넣으면 안 됩니다.

## 이후 API 요청에서 JWT 확인

로그인 이후에는 매 요청에 아래 헤더를 붙입니다.

```http
Authorization: Bearer <accessToken>
```

보호 API 요청은 대략 다음 순서로 처리됩니다.

1. Spring Security 필터 체인이 Authorization 헤더에서 Bearer 토큰을 읽습니다.
2. Resource Server가 설정된 `JwtDecoder`에 토큰 검증을 맡깁니다.
3. 디코더가 `HS256` 서명, 발급자 `demo-project`, 기본 시간 조건(예: 만료)을 검증합니다.
4. `JwtAuthenticationConverter`가 `roles` 클레임을 권한으로 변환합니다. 이 프로젝트는 클레임에 이미 `ROLE_USER`가 들어 있으므로 권한 접두사를 추가하지 않습니다.
5. 검증된 인증 정보가 현재 요청의 `SecurityContext`에서 사용됩니다. 서버 세션에 로그인 상태를 저장하지 않습니다.
6. 토큰이 없거나 유효하지 않으면 보호 API 요청은 거절됩니다.

관련 코드: [`SecurityConfig.java`](src/main/java/com/example/demo/security/SecurityConfig.java#L62)

```mermaid
sequenceDiagram
    autonumber
    actor Client as 클라이언트
    participant Filter as SecurityFilterChain
    participant Decoder as JwtDecoder
    participant Converter as JwtAuthenticationConverter
    participant API as 보호 API

    Client->>Filter: 요청 + Authorization: Bearer token
    Filter->>Decoder: JWT 검증 요청
    Decoder->>Decoder: HS256 서명, iss, 시간 클레임 검사
    Decoder-->>Filter: 검증된 Jwt
    Filter->>Converter: Jwt의 roles 변환
    Converter-->>Filter: Authentication / GrantedAuthority
    Filter->>API: 인증된 요청 전달
    API-->>Client: API 응답
```

## 경로 접근 규칙과 권한의 차이

현재 규칙은 [`SecurityConfig.java`](src/main/java/com/example/demo/security/SecurityConfig.java#L70)에 있습니다.

| 경로 | 토큰 필요 여부 | 현재 규칙 |
| --- | --- | --- |
| `POST /api/auth/login` | 아니요 | `permitAll()` |
| `POST /api/auth/register` | 아니요 | `permitAll()` |
| 그 밖의 요청 | 예 | `.authenticated()` |

`.authenticated()`는 **유효한 사용자로 인증되었는지** 확인합니다. 어떤 사용자가 어떤 데이터에 접근할 수 있는지까지 확인하는 규칙은 아닙니다. 현재 코드는 모든 가입 사용자에게 같은 `ROLE_USER`를 주고, 특정 사용자의 소유권이나 관리자 역할을 검사하는 규칙을 두지 않았습니다. 따라서 유효한 토큰이 있으면 모든 `/api/users` 경로에 진입할 수 있고, 대상 사용자별 권한 검사는 별도로 구현되어야 합니다.

권한별 접근을 추가하려면 URL 규칙과 서비스 계층의 소유권 검사를 함께 설계해야 합니다. `@PreAuthorize`를 사용할 경우에는 메서드 보안 활성화도 필요하며, 단순히 애너테이션만 붙여서는 현재 설정에 적용되지 않습니다.

## API 사용 예시

아래 값은 형식 예시입니다. 실제 계정 비밀번호나 실제 토큰을 문서나 로그에 저장하지 마세요.

```bash
curl -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"user@example.com","password":"example-password"}'
```

응답 형태:

```json
{
  "accessToken": "<signed-jwt>",
  "tokenType": "Bearer",
  "expiresIn": 3600
}
```

응답의 토큰을 보호 API에 전달합니다.

```bash
curl http://localhost:8080/api/users \
  -H 'Authorization: Bearer <signed-jwt>'
```

## 현재 코드의 보안·운영 주의점

### JWT 비밀키 설정

현재 `application.yml`에는 JWT 키가 고정된 값으로 들어 있습니다. `SecurityConfig`는 `app.jwt.secret`을 읽고 Base64 디코딩 뒤 최소 32바이트인지 확인하지만, README가 안내하는 `JWT_SECRET` 환경 변수는 YAML에서 참조되지 않습니다. 그러므로 안내된 환경 변수만 설정해도 고정 값이 대체되지 않습니다.

운영용 설정은 비밀 환경 변수를 명시적으로 참조하고 기본값을 두지 않는 형태로 구성해야 합니다. 예를 들면:

```yaml
app:
  jwt:
    secret: ${JWT_SECRET}
    expiration-seconds: ${JWT_EXPIRATION_SECONDS:900}
```

`JWT_SECRET`은 이 코드가 기대하는 Base64 형식이어야 하고 디코딩 결과가 32바이트 이상이어야 합니다. 환경 변수는 소스에 값을 기록하지 않고 런타임의 비밀 관리 수단으로 주입하세요. 이미 공유된 키는 새 키로 교체해야 하며, 교체하면 이전 키로 발급된 토큰은 더 이상 검증되지 않습니다.

### Stateless와 CSRF

`SessionCreationPolicy.STATELESS`라 서버가 로그인 세션을 만들지 않고, CSRF 보호도 비활성화했습니다. 토큰을 브라우저가 자동으로 붙이는 쿠키가 아니라 `Authorization` 헤더에 넣는 구조에서는 이 조합이 흔히 사용됩니다. 추후 인증 토큰을 쿠키로 옮기면 브라우저가 요청에 쿠키를 자동 첨부할 수 있으므로 CSRF 방어를 다시 설계해야 합니다.

### 만료와 로그아웃

토큰 기본 만료 시간은 1시간입니다. 현재 구현에는 refresh token, 로그아웃 처리, 개별 토큰 폐기 목록이 없습니다. 로그아웃 요청만 추가해도 이미 발급된 JWT를 서버가 자동으로 무효화하지 않습니다. 비밀번호 변경이나 계정 삭제 뒤에도 토큰이 만료될 때까지 남는 동작을 허용할지 정하고, 필요하면 더 짧은 만료 또는 서버 측 취소 전략을 추가해야 합니다.

### 비밀번호 길이

요청의 `@Size(max = 72)`는 문자 수를 제한하지만 BCrypt 입력 한도는 바이트 기준입니다. 한글·이모지처럼 UTF-8에서 여러 바이트를 차지하는 비밀번호는 문자 수가 72보다 작아도 바이트 한도를 넘을 수 있습니다. 등록과 로그인에서 해시 입력 길이가 일관되게 처리되도록 별도 검증을 설계하세요.

## 핵심 파일 빠른 참조

- [로그인 엔드포인트 — `AuthController.java`](src/main/java/com/example/demo/auth/AuthController.java)
- [자격 증명 확인과 JWT 발급 — `AuthService.java`](src/main/java/com/example/demo/auth/AuthService.java)
- [필터 체인, 사용자 로딩, JWT 인코더·디코더 — `SecurityConfig.java`](src/main/java/com/example/demo/security/SecurityConfig.java)
- [로그인 입력 규칙 — `LoginRequest.java`](src/main/java/com/example/demo/auth/LoginRequest.java)
- [로그인 응답 — `LoginResponse.java`](src/main/java/com/example/demo/auth/LoginResponse.java)
- [BCrypt 설정 — `PasswordConfig.java`](src/main/java/com/example/demo/user/PasswordConfig.java)
- [JWT 키와 만료 설정 — `application.yml`](src/main/resources/application.yml)
