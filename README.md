# demo-project

Spring Boot 3.5, Java 21, Gradle, MySQL, Lombok, Bean Validation 기반 사용자 CRUD API 프로젝트입니다.

## 시작하기

1. MySQL에서 `src/main/resources/db/schema.sql`을 실행합니다.
2. 필요하면 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` 환경 변수를 설정합니다. 기본 DB URL은 `application.yml`에 지정되어 있으며 사용자명/비밀번호 기본값은 `root`/`root`입니다.
3. JDK 21 환경에서 프로젝트 폴더에서 실행합니다. Gradle Wrapper가 포함되어 있어 별도 Gradle 설치는 필요하지 않습니다.
4. JWT 서명 키를 설정합니다. 아래 명령은 현재 PowerShell 세션에서 사용할 256비트 키를 만듭니다.

```powershell
$env:JWT_SECRET = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
.\gradlew.bat bootRun
```

## API

| Method | Path | Description |
| --- | --- | --- |
| POST | `/api/users` | JWT 인증 후 사용자 생성 |
| GET | `/api/users` | 사용자 목록 |
| GET | `/api/users/{id}` | 사용자 조회 |
| PUT | `/api/users/{id}` | 사용자 수정 |
| DELETE | `/api/users/{id}` | 사용자 삭제 |
| POST | `/api/auth/login` | 이메일과 비밀번호로 로그인 후 JWT 발급 |
| POST | `/api/auth/register` | 공개 회원가입 |

요청 JSON 예시:

```json
{
  "name": "홍길동",
  "email": "gildong@example.com",
  "password": "change-this-password"
}
```

`password` 열에는 BCrypt 해시를 저장하며 응답 JSON에는 비밀번호를 포함하지 않습니다. 생성과 전체 수정(`PUT`) 모두 이름, 이메일, 비밀번호를 받습니다.

로그인 요청 예시:

```http
POST /api/auth/login
Content-Type: application/json

{"email":"gildong@example.com","password":"change-this-password"}
```

응답의 `accessToken`을 보호된 API 요청에 `Authorization: Bearer <accessToken>` 헤더로 전달합니다. 회원가입(`POST /api/auth/register`)과 로그인은 공개되어 있고, `POST /api/users`를 포함한 사용자 CRUD API는 모두 인증이 필요합니다. 기본 토큰 만료 시간은 3600초이며 `JWT_EXPIRATION_SECONDS`로 바꿀 수 있습니다.
