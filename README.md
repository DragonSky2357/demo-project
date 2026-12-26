# demo-project

Spring Boot 3.5, Java 21, Gradle, MySQL, Lombok, Bean Validation 기반 사용자 CRUD API 프로젝트입니다.

## 시작하기

1. MySQL에서 `src/main/resources/db/schema.sql`을 실행합니다.
2. 필요하면 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` 환경 변수를 설정합니다. 기본값은 `localhost:3306/demo_project`, `root`, `password`입니다.
3. JDK 21 환경에서 프로젝트 폴더에서 실행합니다. Gradle Wrapper가 포함되어 있어 별도 Gradle 설치는 필요하지 않습니다.

```powershell
.\gradlew.bat bootRun
```

## API

| Method | Path | Description |
| --- | --- | --- |
| POST | `/api/users` | 사용자 생성 |
| GET | `/api/users` | 사용자 목록 |
| GET | `/api/users/{id}` | 사용자 조회 |
| PUT | `/api/users/{id}` | 사용자 수정 |
| DELETE | `/api/users/{id}` | 사용자 삭제 |

요청 JSON 예시:

```json
{
  "name": "홍길동",
  "email": "gildong@example.com",
  "password": "change-this-password"
}
```

비밀번호는 BCrypt 해시로 저장하며 응답 JSON에는 포함하지 않습니다. 생성과 전체 수정(`PUT`) 모두 이름, 이메일, 비밀번호를 받습니다.
