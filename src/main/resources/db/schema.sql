-- ============================================================================
-- TRIP Thread MySQL 8.x Schema DDL
-- Source of Truth: TRIP-Thread/docs의 database/schema.dbml (v1.3, 7개 도메인 · 20개 테이블)
-- ERD baseline: https://github.com/TRIP-Thread/docs/blob/70a6a8c8c13b591dc310f3f5cc07882b0d9a5bdb/database/schema.dbml
-- 기존 DB의 이메일 인증 실패 횟수 컬럼 추가 방법은 docs/database/decisions.md ERD-17 참조
-- 기존 DB는 ERD-18에 따라 배포 전에 post_course_places 테이블을 추가한다.
-- Database: trip_thread (utf8mb4 / utf8mb4_0900_ai_ci / InnoDB)
-- ============================================================================

CREATE DATABASE IF NOT EXISTS trip_thread
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_0900_ai_ci;

USE trip_thread;

-- ============================================================================
-- 01. 회원 · 인증 · 공지 (AUTH / USER / NOTICE)
-- ============================================================================

CREATE TABLE IF NOT EXISTS users (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    email             VARCHAR(255) NOT NULL,
    password_hash     VARCHAR(255) NOT NULL,
    nickname          VARCHAR(50)  NOT NULL,
    profile_image_url VARCHAR(500) NULL,
    role              ENUM('USER', 'ADMIN') NOT NULL DEFAULT 'USER',
    deleted_at        DATETIME     NULL,
    created_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_email (email),
    UNIQUE KEY uk_users_nickname (nickname),
    INDEX idx_users_active_nickname (deleted_at, nickname)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS refresh_tokens (
    id         BIGINT   NOT NULL AUTO_INCREMENT,
    user_id    BIGINT   NOT NULL,
    token_hash CHAR(64) NOT NULL,
    expires_at DATETIME NOT NULL,
    revoked_at DATETIME NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_refresh_tokens_hash (token_hash),
    INDEX idx_refresh_tokens_user_active (user_id, revoked_at),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS email_verification_codes (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    email       VARCHAR(255) NOT NULL,
    code_hash   CHAR(64)     NOT NULL,
    purpose     ENUM('SIGNUP', 'PASSWORD_RESET') NOT NULL,
    failed_attempts TINYINT UNSIGNED NOT NULL DEFAULT 0,
    expires_at  DATETIME     NOT NULL,
    verified_at DATETIME     NULL,
    used_at     DATETIME     NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_email_verif_lookup (email, purpose, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS notices (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    author_id  BIGINT       NOT NULL,
    title      VARCHAR(200) NOT NULL,
    content    TEXT         NOT NULL,
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_notices_created (created_at),
    CONSTRAINT fk_notices_author FOREIGN KEY (author_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ============================================================================
-- 02. 장소 · AI 장소 요약 · 개인 저장 (PLACE / BOOT)
-- ============================================================================

CREATE TABLE IF NOT EXISTS places (
    id                BIGINT         NOT NULL AUTO_INCREMENT,
    external_provider VARCHAR(30)    NOT NULL DEFAULT 'TOUR_API',
    external_id       VARCHAR(100)   NOT NULL,
    name              VARCHAR(200)   NOT NULL,
    region            VARCHAR(100)   NOT NULL,
    category          VARCHAR(30)    NOT NULL,
    address           VARCHAR(500)   NOT NULL,
    latitude          DECIMAL(10, 7) NOT NULL,
    longitude         DECIMAL(10, 7) NOT NULL,
    thumbnail_url     VARCHAR(1000)  NOT NULL,
    description       TEXT           NULL,
    created_at        DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_places_external (external_provider, external_id),
    INDEX idx_places_region_category (region, category),
    INDEX idx_places_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS place_ai_summaries (
    place_id          BIGINT       NOT NULL,
    summary_text      TEXT         NOT NULL,
    summary_type      ENUM('INITIAL', 'REVIEW_ENHANCED') NOT NULL DEFAULT 'INITIAL',
    source_post_count INT          NOT NULL DEFAULT 0,
    model_name        VARCHAR(100) NULL,
    generated_at      DATETIME     NOT NULL,
    updated_at        DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (place_id),
    CONSTRAINT fk_place_ai_summaries_place FOREIGN KEY (place_id) REFERENCES places (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS place_bookmarks (
    user_id    BIGINT   NOT NULL,
    place_id   BIGINT   NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, place_id),
    INDEX idx_place_bookmarks_user_created (user_id, created_at),
    CONSTRAINT fk_place_bookmarks_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_place_bookmarks_place FOREIGN KEY (place_id) REFERENCES places (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ============================================================================
-- 03. 여행 피드 · 이미지 · 좋아요 (FEED / BOOT)
-- ============================================================================

CREATE TABLE IF NOT EXISTS posts (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    author_id       BIGINT        NULL,
    content         VARCHAR(1000) NOT NULL,
    is_ai_generated BOOLEAN       NOT NULL DEFAULT FALSE,
    place_mode      ENUM('SINGLE', 'MULTI') NOT NULL DEFAULT 'SINGLE',
    deleted_at      DATETIME      NULL,
    created_at      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_posts_active_created (deleted_at, created_at),
    INDEX idx_posts_author_active (author_id, deleted_at, created_at),
    CONSTRAINT fk_posts_author FOREIGN KEY (author_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS post_images (
    id         BIGINT        NOT NULL AUTO_INCREMENT,
    post_id    BIGINT        NOT NULL,
    place_id   BIGINT        NOT NULL,
    image_url  VARCHAR(1000) NOT NULL,
    sort_order TINYINT       NOT NULL,
    created_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_post_images_order (post_id, sort_order),
    INDEX idx_post_images_place_post (place_id, post_id),
    CONSTRAINT fk_post_images_post FOREIGN KEY (post_id) REFERENCES posts (id),
    CONSTRAINT fk_post_images_place FOREIGN KEY (place_id) REFERENCES places (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS post_course_places (
    post_id     BIGINT NOT NULL,
    day_number  INT NOT NULL,
    visit_order INT NOT NULL,
    place_id    BIGINT NOT NULL,
    PRIMARY KEY (post_id, day_number, visit_order),
    UNIQUE KEY uk_post_course_places_post_place (post_id, place_id),
    CONSTRAINT fk_post_course_places_post FOREIGN KEY (post_id) REFERENCES posts (id),
    CONSTRAINT fk_post_course_places_place FOREIGN KEY (place_id) REFERENCES places (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS post_likes (
    user_id    BIGINT   NOT NULL,
    post_id    BIGINT   NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, post_id),
    INDEX idx_post_likes_post (post_id),
    CONSTRAINT fk_post_likes_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_post_likes_post FOREIGN KEY (post_id) REFERENCES posts (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ============================================================================
-- 04. 여행방 · 채팅 메시지 · 참여 멤버 · 초대 (TRIP / CHAT / INV)
-- (trip_members가 chat_messages(trip_id, id)를 참조하므로 chat_messages를 먼저 생성)
-- ============================================================================

CREATE TABLE IF NOT EXISTS trips (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    title              VARCHAR(100) NOT NULL,
    start_date         DATE         NOT NULL,
    end_date           DATE         NOT NULL,
    planning_version   BIGINT       NOT NULL DEFAULT 0,
    created_by_user_id BIGINT       NOT NULL,
    deleted_at         DATETIME     NULL,
    created_at         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_trips_active_updated (deleted_at, updated_at),
    CONSTRAINT fk_trips_creator FOREIGN KEY (created_by_user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS chat_messages (
    id             BIGINT        NOT NULL AUTO_INCREMENT,
    trip_id        BIGINT        NOT NULL,
    sender_user_id BIGINT        NOT NULL,
    message_type   ENUM('TEXT', 'PLACE_SHARE', 'POST_SHARE') NOT NULL,
    content        VARCHAR(1000) NULL,
    post_id        BIGINT        NULL,
    created_at     DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    UNIQUE KEY uk_chat_messages_trip_id (trip_id, id),
    INDEX idx_chat_messages_trip_timeline (trip_id, created_at, id),
    CONSTRAINT fk_chat_messages_trip FOREIGN KEY (trip_id) REFERENCES trips (id),
    CONSTRAINT fk_chat_messages_sender FOREIGN KEY (sender_user_id) REFERENCES users (id),
    CONSTRAINT fk_chat_messages_post FOREIGN KEY (post_id) REFERENCES posts (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS trip_members (
    id                      BIGINT      NOT NULL AUTO_INCREMENT,
    trip_id                 BIGINT      NOT NULL,
    user_id                 BIGINT      NOT NULL,
    joined_at               DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    joined_after_message_id BIGINT      NULL,
    left_at                 DATETIME    NULL,
    last_read_message_id    BIGINT      NULL,
    created_at              DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_trip_members_trip_user (trip_id, user_id),
    INDEX idx_trip_members_user_active (user_id, left_at),
    INDEX idx_trip_members_trip_active (trip_id, left_at),
    CONSTRAINT fk_trip_members_trip FOREIGN KEY (trip_id) REFERENCES trips (id),
    CONSTRAINT fk_trip_members_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_trip_members_joined_after_msg FOREIGN KEY (trip_id, joined_after_message_id)
        REFERENCES chat_messages (trip_id, id),
    CONSTRAINT fk_trip_members_last_read_msg FOREIGN KEY (trip_id, last_read_message_id)
        REFERENCES chat_messages (trip_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS trip_invitations (
    id              BIGINT   NOT NULL AUTO_INCREMENT,
    trip_id         BIGINT   NOT NULL,
    inviter_user_id BIGINT   NOT NULL,
    invitee_user_id BIGINT   NOT NULL,
    status          ENUM('PENDING', 'ACCEPTED', 'REJECTED') NOT NULL DEFAULT 'PENDING',
    pending_guard   TINYINT GENERATED ALWAYS AS (
        CASE WHEN status = 'PENDING' THEN 1 ELSE NULL END
    ) VIRTUAL,
    responded_at    DATETIME NULL,
    created_at      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_invitations_pending_guard (trip_id, invitee_user_id, pending_guard),
    INDEX idx_invitations_invitee_status (invitee_user_id, status, created_at),
    INDEX idx_invitations_trip_status (trip_id, status),
    CONSTRAINT fk_trip_invitations_trip FOREIGN KEY (trip_id) REFERENCES trips (id),
    CONSTRAINT fk_trip_invitations_inviter FOREIGN KEY (inviter_user_id) REFERENCES users (id),
    CONSTRAINT fk_trip_invitations_invitee FOREIGN KEY (invitee_user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS chat_message_places (
    id         BIGINT   NOT NULL AUTO_INCREMENT,
    trip_id    BIGINT   NOT NULL,
    message_id BIGINT   NOT NULL,
    place_id   BIGINT   NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_chat_msg_places_msg_place (message_id, place_id),
    INDEX idx_chat_msg_places_trip_place (trip_id, place_id, created_at),
    CONSTRAINT fk_chat_msg_places_msg FOREIGN KEY (trip_id, message_id)
        REFERENCES chat_messages (trip_id, id),
    CONSTRAINT fk_chat_msg_places_place FOREIGN KEY (place_id) REFERENCES places (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ============================================================================
-- 06. 공동 여행 일정 — 후보지 · DAY 통합 (PLAN)
-- ============================================================================

CREATE TABLE IF NOT EXISTS trip_plan_places (
    id               BIGINT   NOT NULL AUTO_INCREMENT,
    trip_id          BIGINT   NOT NULL,
    place_id         BIGINT   NOT NULL,
    day_number       INT      NULL,
    visit_order      INT      NULL,
    added_by_user_id BIGINT   NOT NULL,
    created_at       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_trip_plan_places_trip_place (trip_id, place_id),
    INDEX idx_trip_plan_places_schedule (trip_id, day_number, visit_order),
    CONSTRAINT fk_trip_plan_places_trip FOREIGN KEY (trip_id) REFERENCES trips (id),
    CONSTRAINT fk_trip_plan_places_place FOREIGN KEY (place_id) REFERENCES places (id),
    CONSTRAINT fk_trip_plan_places_added_by FOREIGN KEY (added_by_user_id) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ============================================================================
-- 07. AI 여행 일정 · 호출 로그 (AI)
-- ============================================================================

CREATE TABLE IF NOT EXISTS ai_itineraries (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    trip_id            BIGINT       NOT NULL,
    created_by_user_id BIGINT       NOT NULL,
    base_itinerary_id  BIGINT       NULL,
    status             ENUM('DRAFT', 'SAVED') NOT NULL DEFAULT 'DRAFT',
    title              VARCHAR(100) NULL,
    total_days         INT          NOT NULL,
    user_prompt        VARCHAR(500) NULL,
    summary_reason     TEXT         NULL,
    saved_by_user_id   BIGINT       NULL,
    saved_at           DATETIME     NULL,
    created_at         DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    INDEX idx_ai_itineraries_trip_saved (trip_id, status, saved_at),
    CONSTRAINT fk_ai_itineraries_trip FOREIGN KEY (trip_id) REFERENCES trips (id),
    CONSTRAINT fk_ai_itineraries_creator FOREIGN KEY (created_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_ai_itineraries_saver FOREIGN KEY (saved_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_ai_itineraries_base FOREIGN KEY (base_itinerary_id) REFERENCES ai_itineraries (id)
        ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS ai_itinerary_places (
    id              BIGINT       NOT NULL AUTO_INCREMENT,
    ai_itinerary_id BIGINT       NOT NULL,
    place_id        BIGINT       NOT NULL,
    day_number      INT          NOT NULL,
    visit_order     INT          NOT NULL,
    reason          VARCHAR(500) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_ai_itin_places_itin_place (ai_itinerary_id, place_id),
    INDEX idx_ai_itin_places_schedule (ai_itinerary_id, day_number, visit_order),
    CONSTRAINT fk_ai_itin_places_itin FOREIGN KEY (ai_itinerary_id) REFERENCES ai_itineraries (id)
        ON DELETE CASCADE,
    CONSTRAINT fk_ai_itin_places_place FOREIGN KEY (place_id) REFERENCES places (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS ai_call_logs (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    user_id       BIGINT       NULL,
    trip_id       BIGINT       NULL,
    call_type     ENUM('ITINERARY_GENERATE', 'PLACE_SUMMARY', 'INITIAL_FEED') NOT NULL,
    status        ENUM('RUNNING', 'SUCCEEDED', 'FAILED', 'TIMEOUT') NOT NULL DEFAULT 'RUNNING',
    model_name    VARCHAR(100) NULL,
    duration_ms   INT          NULL,
    error_message VARCHAR(500) NULL,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    finished_at   DATETIME     NULL,
    PRIMARY KEY (id),
    INDEX idx_ai_call_logs_rate_limit (user_id, call_type, created_at),
    INDEX idx_ai_call_logs_concurrency (trip_id, call_type, status),
    CONSTRAINT fk_ai_call_logs_user FOREIGN KEY (user_id) REFERENCES users (id),
    CONSTRAINT fk_ai_call_logs_trip FOREIGN KEY (trip_id) REFERENCES trips (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
