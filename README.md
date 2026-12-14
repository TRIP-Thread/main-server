# TRIP THREAD · Backend (`main-server`)

TRIP Thread 백엔드 API, WebSocket/STOMP 실시간 채팅 및 Spring AI 서버 저장소입니다.

## Tech Stack

| 구분 | 기술 |
| --- | --- |
| Language & Build | Java 21, Maven (Maven Wrapper `mvnw`) |
| Framework | Spring Boot 4.2.0, Spring Security, Spring WebSocket(STOMP) |
| Persistence | MyBatis 4.1.0, MySQL 8.x |
| Auth | JWT (`jjwt` 0.12.6, Access Body + `HttpOnly` Refresh Cookie), SMTP 이메일 인증 |
| AI | Spring AI 2.0.2 (`spring-ai-starter-model-openai`, OpenAI / SSAFY GMS 호환) |
| API Docs | Springdoc OpenAPI / Swagger UI 3.0.3 |

## Getting Started (로컬 개발 환경)

### 1. MySQL 데이터베이스 및 스키마 생성

```sql
CREATE DATABASE IF NOT EXISTS trip_thread
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;
```

생성 후 `src/main/resources/db/schema.sql`을 `trip_thread` DB에 실행합니다.

### 2. 로컬 설정 파일 생성 (Git 미추적)

`src/main/resources/application-local.yml.example`을 복사하여 `application-local.yml`을 생성하고 로컬 DB·JWT·SMTP·AI 키를 입력합니다.

```bash
cp src/main/resources/application-local.yml.example src/main/resources/application-local.yml
```

JWT 서명 키는 32바이트 이상으로 만들어 로컬 설정의 `app.jwt.secret`에 입력합니다. 배포 환경에서는 `JWT_SECRET` 환경변수로 주입합니다. 서명 키를 설정하지 않으면 애플리케이션이 시작되지 않습니다.

### 3. STS 임포트 또는 CLI 실행

- **STS (Eclipse)**: `File` → `Import` → `Maven` → `Existing Maven Projects`로 `main-server` 폴더 선택
- **테스트 실행**:
  ```bash
  # Windows
  .\mvnw.cmd test

  # macOS / Linux
  ./mvnw test
  ```
- **로컬 서버 실행 (`local` 프로파일)**:
  ```bash
  .\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=local
  ```
- **Swagger UI** (로컬 프로파일): `http://localhost:8080/swagger-ui.html`
- **Health Check**: `GET http://localhost:8080/api/v1/health`

## Documentation (SSOT)

- 협업 규칙 및 Git 컨벤션: [`TRIP-Thread/.github/CONTRIBUTION.md`](https://github.com/TRIP-Thread/.github/blob/main/CONTRIBUTION.md)
- 폴더 구조·코딩 컨벤션·API·에러 코드·ERD: [`TRIP-Thread/docs`](https://github.com/TRIP-Thread/docs)
