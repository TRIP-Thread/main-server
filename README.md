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

### 공동 일정 자동차 경로 (선택)

서버 실행 환경에 카카오 REST API 키를 `KAKAO_REST_API_KEY`로 설정합니다. [카카오모빌리티 다중 경유지 길찾기](https://developers.kakaomobility.com/guide/navi-api/waypoints) 사용 권한과 호출 한도를 확인하세요. 활성 멤버가 DAY별 경로를 요청할 때 등록된 2~32곳의 좌표만 전송합니다. 키 미설정이나 외부 오류 시 경로 조회만 `503 PLAN_ROUTE_UNAVAILABLE`을 반환합니다.

검증 시 로그인한 멤버로 공동 일정을 열고 전체 지도와 개별 DAY의 도로 경로를 확인합니다. 방문 순서와 구간 수, 거리와 시간 합계, 변경 이전 버전의 409 응답을 확인합니다.

### 1. MySQL 데이터베이스 및 스키마 생성

```sql
CREATE DATABASE IF NOT EXISTS trip_thread
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;
```

생성 후 `src/main/resources/db/schema.sql`을 `trip_thread` DB에 실행합니다.

기존 DB에서는 서버를 갱신하기 전에 [ERD-18](https://github.com/TRIP-Thread/docs/blob/main/database/decisions.md#erd-18-피드-여행-코스-보존-2026-12-23)에 따라
[실행용 DDL](src/main/resources/db/schema.sql)의 `CREATE TABLE IF NOT EXISTS post_course_places` 구문을 적용합니다.
코스가 없는 글의 목록과 상세 조회에도 이 테이블이 필요합니다. 기존 게시물 데이터는 그대로 유지합니다.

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

## 채팅 REST 및 WebSocket/STOMP

- 내역 조회: `GET /api/v1/trips/{tripId}/messages?size=30&beforeMessageId=...`
- 읽음 처리: `POST /api/v1/trips/{tripId}/messages/read` (요청 본문 없음)
- WebSocket: `ws://localhost:8080/ws/chat`
- STOMP CONNECT 헤더: `Authorization: Bearer {accessToken}`, `tripId: {tripId}`
- 구독: `/topic/trips/{tripId}/messages`, `/user/queue/errors`
- 텍스트 SEND: `/app/trips/{tripId}/messages`, JSON 본문 `{"content":"메시지"}`

한 연결은 한 여행방에 속합니다. 현재 참여 이후 내역만 조회할 수 있으며, 이탈하면 해당 방의 모든 연결을 종료합니다.
인증·권한 오류는 STOMP ERROR 후 연결을 종료하고, 입력 오류는 요청한 세션의 오류 큐에 전달합니다.
Swagger에서는 REST를 확인할 수 있고, 실시간 송수신은 STOMP 클라이언트로 확인합니다.

- 공유: `POST /api/v1/trips/{tripId}/messages/share`
  - 장소: `{"type":"PLACE_SHARE","placeId":1}`
  - 게시물: `{"type":"POST_SHARE","postId":1}`
  - 201 응답의 메시지와 같은 카드를 커밋 후 위 구독 경로로 발행합니다.
- 공유 장소: `GET /api/v1/trips/{tripId}/shared-places?page=0&size=20` (size 최대 50)

공유 당시 장소 참조를 저장하므로 원본 게시물이 삭제되거나 작성자가 탈퇴해도 장소는 보존됩니다.
이용 불가 게시물은 `post.deleted=true`이고 작성자·본문·썸네일은 null입니다.
카드와 모아보기의 등록 상태는 조회 시점의 해당 방 공동 일정을 반영합니다.
모아보기는 참여 전 공유까지 포함한 방 전체 장소를 중복 제거하고 최근 공유 시각·장소 ID 내림차순으로 정렬합니다.

### 채팅 MySQL 및 실제 STOMP 통합 테스트

전용 `chat_it_*` 스키마에 `db/schema.sql`을 적용합니다.
적용 시 CREATE DATABASE와 USE의 스키마명을 테스트 스키마명으로 변경합니다.
`ChatMySqlIntegrationTest`는 참여 경계·커서·읽음 경합·롤백을 검증하고,
`ChatWebSocketMySqlIntegrationTest`는 임의 포트에서 실제 WebSocket/STOMP 프레임으로
송수신·세션별 오류·인증 만료·다중 탭 이탈·재입장·커밋 후 발행을 검증합니다.

```powershell
$env:CHAT_IT_DB_URL = 'jdbc:mysql://127.0.0.1:3306/chat_it_local?serverTimezone=Asia/Seoul'
$env:CHAT_IT_DB_USERNAME = '<테스트 DB 사용자>'
$env:CHAT_IT_DB_PASSWORD = '<테스트 DB 비밀번호>'
.\mvnw.cmd -B "-Dtest=ChatMySqlIntegrationTest,ChatSharingMySqlIntegrationTest,ChatSharingPersistenceMySqlIntegrationTest,ChatWebSocketMySqlIntegrationTest" test
```

`ChatSharingMySqlIntegrationTest`는 공유 요청·카드·참조 보존·등록 상태·모아보기·참여 경계·롤백을,
`ChatSharingPersistenceMySqlIntegrationTest`는 참조 저장·중복 집계·공동 일정 상태 조회를 검증합니다.
실제 STOMP 테스트에는 REST 응답과 수신 카드 일치, 공유 롤백 및 재입장 검증도 포함됩니다.
DB 환경변수가 없거나 전용 스키마 이름 규칙을 만족하지 않으면 위 통합 테스트는 건너뜁니다.
단위·MVC·채널 보안 테스트는 DB 없이 기본 Maven 테스트에서 실행합니다.

## AI 추천안 공동 일정 적용

사용자가 확인 화면에서 승인한 뒤 `POST /api/v1/trips/{tripId}/plan/apply-ai`를 호출합니다.

```json
{"aiItineraryId":301,"expectedVersion":8}
```

동일 여행방의 `DRAFT` 또는 `SAVED` 추천안을 조회해 현재 기간 안의 DAY에 추천 순서로 배치합니다.
기간을 초과한 추천 장소와 새 DAY 배치에서 빠진 기존 장소는 후보지로 이동합니다.
기존 등록 장소는 등록 ID·등록자·등록 시각을 보존하고, 미등록 추천 장소는 다시 등록합니다.
성공 응답은 `200 OK`와 전체 공동 일정이며, 버전은 한 번 증가합니다.
확인 후 일정이나 기간이 변경됐으면 `409 PLAN_VERSION_CONFLICT`와 `details.currentVersion`을 반환하므로,
최신 공동 일정·추천안을 다시 조회하고 사용자 승인을 다시 받아야 합니다.

AI 원본과 채팅 공유 참조는 보존합니다. 적용 과정은 저장된 추천안만 읽으며 LLM을 호출하지 않습니다.
AI 생성·관리의 공동 일정 조회는 기존 `PlanService.getPlan()` 연동을 사용합니다.

## 피드 여행 코스 MySQL 통합 테스트

테스트 전용 `feed_it_*` 스키마에 [실행용 DDL](src/main/resources/db/schema.sql)을 적용합니다.
`CREATE DATABASE`와 `USE`의 DB 이름을 모두 테스트 스키마명으로 바꿉니다.
`FEED_IT_DB_URL`, `FEED_IT_DB_USERNAME`, `FEED_IT_DB_PASSWORD`를 테스트 DB에 맞게 설정한 뒤 아래 명령을 실행합니다.

```powershell
.\mvnw.cmd -B "-Dtest=FeedMySqlIntegrationTest,FeedCommandMySqlIntegrationTest" test
```

코스는 [피드 API 명세](https://github.com/TRIP-Thread/docs/blob/main/api/place-feed.md)의 `course`로 선택 첨부합니다.
등록 후 여행방이 바뀌어도 게시 당시의 DAY와 방문 순서는 유지됩니다. 채팅에 공유되는 장소는 기존 사진 태그 기준입니다.

## 공동 일정 MySQL 통합 테스트

`PlanMySqlIntegrationTest`는 공동 일정 조회·추가·이동·제거·방문 순서 변경을 검증합니다.
같은 버전의 동시 수정 충돌, 실패 시 롤백, 참여 권한, 공유 장소 참조 보존과 기간 변경 연동도 포함합니다.
`PlanAiApplicationMySqlIntegrationTest`는 DRAFT/SAVED 적용, 기간 차이, 장소 재등록,
등록 정보·AI 원본·공유 참조 보존, 재조회 일치, 적용 간/기간 변경과의 경쟁 및 부분 실패 롤백을 검증합니다.
테스트 전용 `plan_it_*` 스키마에 [스키마 DDL](src/main/resources/db/schema.sql)을 적용합니다.
적용할 때 `CREATE DATABASE`와 `USE`의 스키마명을 테스트 스키마명으로 바꿉니다.
`PLAN_IT_DB_URL`이 해당 스키마를 가리킬 때만 이 테스트가 실행됩니다.

```powershell
$env:PLAN_IT_DB_URL = 'jdbc:mysql://127.0.0.1:3306/plan_it_local?serverTimezone=Asia/Seoul'
$env:PLAN_IT_DB_USERNAME = '<테스트 DB 사용자>'
$env:PLAN_IT_DB_PASSWORD = '<테스트 DB 비밀번호>'
.\mvnw.cmd -B "-Dtest=PlanMySqlIntegrationTest,PlanAiApplicationMySqlIntegrationTest" test
```

## 공지사항 관리용 ADMIN 초기 계정

대상 DB와 JWT 설정을 확인하고 새 PowerShell에서 실행합니다. `bootstrap` 프로파일과
`--app.bootstrap.target=admin`을 함께 지정할 때만 동작합니다. 이메일은 최대 255자,
비밀번호는 8자 이상이면서 UTF-8 기준 최대 72바이트, 닉네임은 최대 50자입니다.
실제 값은 커밋하지 말고 비밀번호를 명령행 인자나 로그에 남기지 마세요. SQL 파라미터 로깅도 끕니다.

```powershell
try {
    $env:APP_BOOTSTRAP_ADMIN_EMAIL = Read-Host '이메일'
    $env:APP_BOOTSTRAP_ADMIN_NICKNAME = Read-Host '닉네임'
    $env:APP_BOOTSTRAP_ADMIN_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host '비밀번호' -AsSecureString)).Password
    .\mvnw.cmd -B spring-boot:run `
      "-Dspring-boot.run.profiles=local,bootstrap" `
      "-Dspring-boot.run.jvmArguments=-Dspring.devtools.restart.enabled=false" `
      "-Dspring-boot.run.arguments=--app.bootstrap.target=admin"
} finally {
    Remove-Item Env:APP_BOOTSTRAP_ADMIN_EMAIL, Env:APP_BOOTSTRAP_ADMIN_NICKNAME, Env:APP_BOOTSTRAP_ADMIN_PASSWORD -ErrorAction SilentlyContinue
}
```

`ADMIN seed result=created` 또는 `skipped`를 확인하고 Ctrl+C로 종료합니다.
같은 이메일의 활성 ADMIN은 비밀번호와 닉네임을 유지합니다. 기존 USER 또는 탈퇴 계정의 이메일,
신규 계정의 닉네임 중복(탈퇴 포함)은 오류로 중단합니다.

`AdminSeedMySqlIntegrationTest`는 전용 `admin_seed_it_*` 스키마에 `users` 테이블을 생성하고 검증합니다.
`ADMIN_SEED_IT_DB_URL`, `ADMIN_SEED_IT_DB_USERNAME`, `ADMIN_SEED_IT_DB_PASSWORD`를 설정한 뒤
`.\mvnw.cmd -B "-Dtest=AdminSeedMySqlIntegrationTest" test`로 실행합니다.

## 서귀포시 초기 장소 구축

일반 기동에서는 수집기가 등록되지 않습니다. Java 21과 로컬 JWT 설정을 준비하고
대상 스키마의 `places` 테이블과 접속 계정을 확인합니다. 처음에는 빈 격리 스키마를 사용합니다.
`db/schema.sql` 전체를 실행하면 `USE trip_thread`로 전환되므로 격리 DB에는
`CREATE TABLE IF NOT EXISTS places` 문만 적용합니다. UPSERT의 행 별칭은 MySQL 8.0.19 이상에서 지원합니다.

온라인 요청에만 `app.tour-api.service-key`가 필요합니다. Git에서 제외한 로컬 설정을 사용하거나
환경변수 `TOUR_API_SERVICE_KEY`로 주입합니다. 같은 키가 로컬 설정에도 있다면 해당 설정이 우선할 수 있습니다.
키나 요청 URL을 로그에 남기는 HTTP 디버그 옵션은 사용하지 않습니다.

```powershell
# 실제로 준비한 DB와 Git 저장소 밖의 회차 경로로 변경합니다.
$env:SPRING_DATASOURCE_URL = 'jdbc:mysql://localhost:3306/place_it_example?serverTimezone=Asia/Seoul&characterEncoding=UTF-8'
$seedDirectory = 'C:/SSAFY/data/trip-thread/seogwipo/run-example'
$seedMode = 'sample'
$limit = 5
.\mvnw.cmd -B spring-boot:run "-Dspring-boot.run.profiles=local,bootstrap" "-Dspring-boot.run.jvmArguments=-Dspring.devtools.restart.enabled=false -Djdk.httpclient.redirects.retrylimit=1" "-Dspring-boot.run.arguments=--app.bootstrap.places.mode=$seedMode --app.bootstrap.places.directory=$seedDirectory --app.bootstrap.places.max-requests=$limit"
```

각 실행의 마지막 요약을 확인한 뒤 Ctrl+C로 종료합니다. 웹 서버는 127.0.0.1의 임시 포트에 뜹니다.
같은 회차에서 모드와 최초 요청 상한을 변경한 뒤 마지막 명령을 다시 실행합니다.
실행을 마치면 이 셸의 DB 설정을 원래대로 복원합니다.

| 모드 | 처리 범위 |
| --- | --- |
| `sample` | 세 분류 표본과 상세를 저장하고 한국관광공사 이미지 호스트의 HTTPS 응답을 확인합니다. 미확인 호스트는 HTTP 원본을 유지합니다. DB 쓰기는 없습니다. |
| `collect` | 표본과 정상 페이지를 재사용하고, 유형별 총건수와 중복을 검증한 뒤 기본 정보를 한 트랜잭션으로 저장합니다. 소개문은 건별로 보완합니다. 중단 시 같은 회차로 재개합니다. |
| `retry` | 실행 시작 시점의 실패 ID만 처리합니다. DB 소개문이나 정상 상세 파일이 있으면 다시 요청하지 않습니다. |
| `replay` | 완전한 로컬 목록으로 DB를 재구성합니다. 외부 호출과 원본·실패 목록 갱신이 없습니다. 상세 누락은 `missing`으로 보고합니다. |

- `max-requests`는 실행별 최초 요청 상한입니다. 생략하면 별도 상한이 없습니다. 이전 조사 기준 총 466회 중 표본에 5회를 썼다면 다음 `collect`는 461로 설정합니다. 실제 건수는 달라질 수 있습니다. 재시도는 별도이므로 잔여 한도를 확인합니다. `replay`는 0으로 지정할 수 있습니다.
- `application-bootstrap.yml`에서 서귀포시 50/130, 유형 12·39, 페이지 크기 100, 최소 간격 300ms, 연결 5초, 응답 10초를 지정합니다. 일시 오류는 최초 요청 후 1초·2초 간격으로 최대 두 번 더 시도합니다. JVM 옵션으로 JDK 내부 재시도를 제한합니다. 인증·한도 오류 시 실행을 멈춥니다.
- 회차별 `manifest.json`에 조건·유형별 총건수·이미지 점검 결과·완료 단계를 보관합니다. 조건이나 총건수가 달라지거나 동일 ID의 기본 정보가 충돌하면 원본을 검토하고 새 회차를 사용합니다. 한 회차는 동시에 한 프로세스만 실행합니다.
- `list/<유형>/page-001.json`, `detail/<contentId>.json`은 DB 적용 전에 저장됩니다. DB 오류를 해결한 뒤 같은 모드를 재실행합니다. `failed-content-ids.json`에는 상세 요청이 실패한 ID만 남습니다. 정상 응답의 빈 소개문은 `empty`, DB에만 있는 소개문은 `dbOnly`, 중단으로 남은 작업은 `unprocessed`로 구분합니다.
- `List`의 수신 수에서 제외·중복을 뺀 합과 `Basic committed`를 비교합니다. `Detail`의 실패·누락·DB 전용 건수를 확인하고 `Counts`의 목록·상세·재시도 수를 합산합니다. 빈 검증 DB에서 `replay`를 두 번 실행해 외부 호출 0회, 동일한 외부 ID별 내부 ID와 행 수를 확인한 후 대상 개발 DB에 재적재합니다.

통합 테스트는 수집기와 별도로 `PLACE_IT_DB_URL`, `PLACE_IT_DB_USERNAME`, `PLACE_IT_DB_PASSWORD`를 사용합니다.
`place_it_*` 전용 테스트 스키마에서만 실행하고 실제 실행 건수와 건너뛴 건수를 확인합니다.

```powershell
.\mvnw.cmd -B "-Dtest=TourApiPlaceSeederTest,TourApiClientTest,TourApiSnapshotStoreTest,TourApiPlaceNormalizerTest" test
.\mvnw.cmd -B "-Dtest=PlaceSeedMySqlIntegrationTest" test
.\mvnw.cmd -B test
```

## 여행방 목록 MySQL 통합 테스트

`TripListMySqlIntegrationTest`는 초대 수락, 이탈, 재입장 전후의 목록과 최근 메시지 및 읽지 않은 수를 검증합니다.
`trip_list_it_*` 전용 스키마에 검증 데이터를 생성합니다. [스키마 DDL](src/main/resources/db/schema.sql)을 적용할 때 앞부분의
`CREATE DATABASE`와 `USE`에 있는 스키마명을 테스트 스키마명으로 바꾼 SQL을 사용합니다.

아래 변수에 테스트 DB 접속 정보를 설정한 뒤 실행합니다. `TRIP_LIST_IT_DB_URL`에 해당 스키마를 가리키는
MySQL JDBC URL이 설정돼 있을 때만 이 테스트가 실행됩니다.

```powershell
$env:TRIP_LIST_IT_DB_URL = 'jdbc:mysql://127.0.0.1:3306/trip_list_it_local?serverTimezone=Asia/Seoul'
$env:TRIP_LIST_IT_DB_USERNAME = '<테스트 DB 사용자>'
$env:TRIP_LIST_IT_DB_PASSWORD = '<테스트 DB 비밀번호>'
.\mvnw.cmd -B "-Dtest=TripListMySqlIntegrationTest" test
```

## 여행 기간 변경 MySQL 통합 테스트

`TripPeriodMySqlIntegrationTest`는 기간 단축 시 후보지 이동, 같은 버전의 동시 수정 충돌, 기간·장소·버전의 롤백을 검증합니다.
위 목록 테스트와 같은 방법으로 [스키마 DDL](src/main/resources/db/schema.sql)을 `trip_period_it_*` 전용 스키마에 적용합니다.
`TRIP_PERIOD_IT_DB_URL`이 해당 스키마를 가리킬 때만 테스트가 실행됩니다.

```powershell
$env:TRIP_PERIOD_IT_DB_URL = 'jdbc:mysql://127.0.0.1:3306/trip_period_it_local?serverTimezone=Asia/Seoul'
$env:TRIP_PERIOD_IT_DB_USERNAME = '<테스트 DB 사용자>'
$env:TRIP_PERIOD_IT_DB_PASSWORD = '<테스트 DB 비밀번호>'
.\mvnw.cmd -B "-Dtest=TripPeriodMySqlIntegrationTest" test
```

## 서귀포시 초기 AI 장소 요약과 추천 피드

`local,bootstrap`에서 한 번에 한 대상만 실행합니다. 기존 장소 명령은 `--app.bootstrap.target=places`를 생략해도 됩니다.
같은 DB에서는 장소 수집·갱신을 끝낸 뒤 AI 요약과 피드를 실행합니다.
AI 작업은 TourAPI 설정이나 회차 폴더가 필요 없습니다. `local`만 활성화할 때는 시더가 실행되지 않습니다.

1. 대상 DB와 AI 제공자, 모델, 잔여 한도를 확인합니다. Git에서 제외된 로컬 설정이나 환경변수로 키를 주입합니다.
   Spring AI 2.0.2에서는 기본 주소에 `/v1`까지 포함합니다. 사용하는 키와 모델에 맞춰
   OpenAI는 `https://api.openai.com/v1`, SSAFY GMS는 `https://gms.ssafy.io/gmsapi/api.openai.com/v1`로 설정합니다.
2. 먼저 `sample`로 요약 6건(분류별 최대 2건)과 피드 4건(분류별 단건과 코스 1건)을 별도로 확인합니다.
   실제 호출 비용이 발생하고 `ai_call_logs`가 기록됩니다. 요약·게시물·이미지는 저장하지 않습니다.
3. 콘솔의 장소 ID로 사실관계와 장소명을 대조합니다. 요약은 객관적인 두 문장으로 요청하며 검증 기준은 2~3문장입니다.
   피드는 친구에게 여행을 제안하는 말투, 줄바꿈, 코스 순서, 실제 방문 후기처럼 읽히는 표현이 없는지 확인합니다.
   표본은 고정된 결과를 저장하지 않으므로 전체 실행 시 문구가 달라질 수 있습니다.

```powershell
$target = 'summaries' # 다음 실행은 'feeds'
$mode = 'sample'
$limit = 6 # 피드 표본은 4
$baseUrl = 'https://api.openai.com/v1' # SSAFY GMS는 'https://gms.ssafy.io/gmsapi/api.openai.com/v1'
.\mvnw.cmd -B spring-boot:run `
  "-Dspring-boot.run.profiles=local,bootstrap" `
  "-Dspring-boot.run.jvmArguments=-Dspring.devtools.restart.enabled=false" `
  "-Dspring-boot.run.arguments=--app.bootstrap.target=$target --app.bootstrap.$target.mode=$mode --app.bootstrap.$target.max-requests=$limit --spring.ai.openai.chat.base-url=$baseUrl"
```

각 실행 집계를 확인한 뒤 Ctrl+C로 종료합니다. 표본 승인 후에만 `$mode = 'full'`로 변경하고
대상별 호출 상한을 지정해 같은 명령을 실행합니다. 상한을 생략하면 선정된 전체를 처리합니다.

- 요약은 서귀포시 TourAPI 장소 중 어떤 유형의 요약도 없는 행만 생성합니다.
- 피드는 관광지·카페·음식점 각 5건, 관광지와 카페 2건, 관광지와 음식점 1건, 세 분류 코스 2건입니다.
  코스의 모든 장소 간 직선거리는 5km 이내입니다. 기존 AI 피드에 사용된 장소와 이미지 URL은 제외합니다.
  논리 삭제 이력도 포함하며 후보가 부족하면 해당 구성을 줄이고 경고합니다.
- 피드는 AI 생성으로 표시합니다. 친구에게 여행을 제안하는 짧은 SNS 대화체로 작성하고, 본문의 줄바꿈을 보존합니다.
  장소 정보는 등록된 자료를 바탕으로 쓰며, 실제 방문·시식 경험을 꾸며내는 문구는 허용하지 않습니다.
- DB 트랜잭션 밖에서 순차 호출합니다. 제한 시간은 30초이며 자동 재시도는 끕니다.
  타임아웃·형식 오류는 해당 건을 건너뛰고 인증·한도·저장 오류는 중단합니다.
  `failed`, `skipped`, `unprocessed`와 호출 로그를 확인하고 원인을 해결한 뒤 재실행합니다.
  강제 종료로 남은 `RUNNING`은 생성 완료로 간주하지 않습니다.

### 격리 MySQL 검증

매번 비어 있는 전용 `place_it_ai_*` 스키마와 테스트 계정을 준비합니다.
테스트는 필요한 테이블만 생성하며 이미지 삽입 실패 검증을 위해 해당 스키마의 TRIGGER 권한을 사용합니다.
바이너리 로그 설정으로 트리거 생성이 제한되는 환경에서는 `--skip-log-bin`을 지정한 별도의 테스트 MySQL 인스턴스를 사용합니다.
접속 정보는 `AI_SEED_IT_DB_URL`(예시 `jdbc:mysql://localhost:3306/place_it_ai_001`),
`AI_SEED_IT_DB_USERNAME`, `AI_SEED_IT_DB_PASSWORD`로 전달합니다. LLM 응답은 모의 처리합니다.

```powershell
.\mvnw.cmd -B "-Dtest=BootstrapTargetTest,InitialFeedSelectorTest,AiContentGenerationServiceTest,AiSeedMySqlIntegrationTest" test
```

## Documentation (SSOT)

- 협업 규칙 및 Git 컨벤션: [`TRIP-Thread/.github/CONTRIBUTION.md`](https://github.com/TRIP-Thread/.github/blob/main/CONTRIBUTION.md)
- 폴더 구조·코딩 컨벤션·API·에러 코드·ERD: [`TRIP-Thread/docs`](https://github.com/TRIP-Thread/docs)
