package com.tripthread.global.error;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {

    // COMMON
    COMMON_INVALID_INPUT(HttpStatus.BAD_REQUEST, "입력값이 올바르지 않습니다."),
    COMMON_BAD_REQUEST(HttpStatus.BAD_REQUEST, "잘못된 요청 형식입니다."),
    COMMON_UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "인증이 필요합니다. 로그인 후 이용해 주세요."),
    COMMON_FORBIDDEN(HttpStatus.FORBIDDEN, "해당 요청에 대한 접근 권한이 없습니다."),
    COMMON_NOT_FOUND(HttpStatus.NOT_FOUND, "요청하신 리소스를 찾을 수 없습니다."),
    COMMON_METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 HTTP 메서드입니다."),
    COMMON_INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 내부 오류가 발생했습니다."),

    // FILE
    FILE_EMPTY(HttpStatus.BAD_REQUEST, "업로드할 파일이 비어 있습니다."),
    FILE_INVALID_TYPE(HttpStatus.BAD_REQUEST, "허용되지 않는 이미지 형식입니다. (jpg, jpeg, png, webp만 가능)"),
    FILE_SIZE_EXCEEDED(HttpStatus.BAD_REQUEST, "파일 크기는 최대 5MB까지 업로드할 수 있습니다."),
    FILE_STORAGE_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "파일 저장 처리 중 오류가 발생했습니다."),

    // AUTH
    AUTH_EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 사용 중인 이메일입니다."),
    AUTH_EMAIL_COOLDOWN(HttpStatus.TOO_MANY_REQUESTS, "인증 코드는 60초 후에 다시 요청할 수 있습니다."),
    AUTH_EMAIL_SEND_FAILED(HttpStatus.BAD_GATEWAY, "인증 이메일 발송에 실패했습니다. 잠시 후 다시 시도해 주세요."),
    AUTH_EMAIL_CODE_INVALID(HttpStatus.BAD_REQUEST, "인증 코드가 일치하지 않습니다."),
    AUTH_EMAIL_CODE_ATTEMPTS_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "인증 코드를 5회 잘못 입력했습니다. 새 코드를 요청해 주세요."),
    AUTH_EMAIL_CODE_EXPIRED(HttpStatus.BAD_REQUEST, "인증 코드 유효시간(5분)이 만료되었습니다."),
    AUTH_EMAIL_CODE_ALREADY_USED(HttpStatus.BAD_REQUEST, "이미 사용된 인증 코드입니다."),
    AUTH_EMAIL_NOT_VERIFIED(HttpStatus.BAD_REQUEST, "이메일 인증을 먼저 완료해 주세요."),
    AUTH_PASSWORD_MISMATCH(HttpStatus.BAD_REQUEST, "비밀번호와 비밀번호 확인이 일치하지 않습니다."),
    AUTH_INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 올바르지 않습니다."),
    AUTH_WITHDRAWN_USER(HttpStatus.UNAUTHORIZED, "탈퇴한 계정으로 로그인할 수 없습니다."),
    AUTH_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "액세스 토큰이 만료되었습니다."),
    AUTH_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "유효하지 않은 인증 토큰입니다."),
    AUTH_REFRESH_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "리프레시 토큰이 유효하지 않거나 만료되었습니다. 다시 로그인해 주세요."),

    // USER & NOTICE
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "사용자를 찾을 수 없습니다."),
    USER_NICKNAME_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다."),
    USER_INVALID_CURRENT_PASSWORD(HttpStatus.BAD_REQUEST, "현재 비밀번호가 일치하지 않습니다."),
    NOTICE_NOT_FOUND(HttpStatus.NOT_FOUND, "공지사항을 찾을 수 없습니다."),

    // PLACE & FEED
    PLACE_NOT_FOUND(HttpStatus.NOT_FOUND, "장소를 찾을 수 없습니다."),
    PLACE_CATEGORY_INVALID(HttpStatus.BAD_REQUEST, "올바르지 않은 장소 카테고리입니다."),
    PLACE_EXTERNAL_API_ERROR(HttpStatus.BAD_GATEWAY, "외부 관광 정보 조회 중 오류가 발생했습니다."),
    FEED_POST_NOT_FOUND(HttpStatus.NOT_FOUND, "게시물을 찾을 수 없습니다."),
    FEED_FORBIDDEN(HttpStatus.FORBIDDEN, "본인이 작성한 게시물만 수정·삭제할 수 있습니다."),
    FEED_IMAGE_COUNT_INVALID(HttpStatus.BAD_REQUEST, "게시물 이미지는 최소 1장, 최대 5장까지 등록할 수 있습니다."),
    FEED_PLACE_MAPPING_REQUIRED(HttpStatus.BAD_REQUEST, "모든 이미지에 유효한 장소를 연결해야 합니다."),
    FEED_COURSE_INVALID(HttpStatus.BAD_REQUEST, "첨부할 여행 코스의 날짜와 장소 순서를 확인해 주세요."),

    // TRIP & INVITATION
    TRIP_NOT_FOUND(HttpStatus.NOT_FOUND, "여행방을 찾을 수 없습니다."),
    TRIP_FORBIDDEN(HttpStatus.FORBIDDEN, "해당 여행방의 참여 멤버만 접근할 수 있습니다."),
    TRIP_INVALID_DATE_RANGE(HttpStatus.BAD_REQUEST, "여행 종료일은 시작일보다 빠를 수 없습니다."),
    INV_NOT_FOUND(HttpStatus.NOT_FOUND, "초대 정보를 찾을 수 없습니다."),
    INV_FORBIDDEN(HttpStatus.FORBIDDEN, "초대 대상 본인만 응답할 수 있습니다."),
    INV_SELF_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "자기 자신은 초대할 수 없습니다."),
    INV_ALREADY_MEMBER(HttpStatus.CONFLICT, "이미 여행방에 참여 중인 사용자입니다."),
    INV_ALREADY_PENDING(HttpStatus.CONFLICT, "이미 초대가 대기 중인 사용자입니다."),
    INV_ALREADY_RESPONDED(HttpStatus.CONFLICT, "이미 처리된 초대입니다."),
    INV_TRIP_DELETED(HttpStatus.CONFLICT, "삭제된 여행방의 초대에는 응답할 수 없습니다."),

    // CHAT & PLAN
    CHAT_MESSAGE_EMPTY(HttpStatus.BAD_REQUEST, "메시지 내용을 입력해 주세요."),
    CHAT_MESSAGE_TOO_LONG(HttpStatus.BAD_REQUEST, "메시지는 최대 1,000자까지 입력할 수 있습니다."),
    CHAT_SHARE_TARGET_INVALID(HttpStatus.BAD_REQUEST, "공유할 장소 또는 게시물 정보가 올바르지 않습니다."),
    PLAN_PLACE_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 해당 여행방 공동 일정에 등록된 장소입니다."),
    PLAN_PLACE_NOT_FOUND(HttpStatus.NOT_FOUND, "공동 일정에 등록되지 않은 장소입니다."),
    PLAN_INVALID_DAY_NUMBER(HttpStatus.BAD_REQUEST, "여행 기간 범위를 벗어난 DAY 번호입니다."),
    PLAN_ROUTE_UNSUPPORTED(HttpStatus.BAD_REQUEST, "위치가 확인되는 장소 2~32곳으로 구성된 DAY를 선택해 주세요."),
    PLAN_ROUTE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "자동차 경로를 불러올 수 없습니다. 잠시 후 다시 시도해 주세요."),
    PLAN_VERSION_CONFLICT(HttpStatus.CONFLICT, "다른 멤버가 일정을 먼저 수정했습니다. 최신 일정을 다시 불러와 주세요."),

    // AI
    AI_NO_REGISTERED_PLACES(HttpStatus.BAD_REQUEST, "공동 일정에 등록된 장소가 없어 AI 일정을 생성할 수 없습니다."),
    AI_CONCURRENT_GENERATION(HttpStatus.CONFLICT, "현재 이 여행방에서 AI 일정 생성이 진행 중입니다. 잠시 후 다시 시도해 주세요."),
    AI_RATE_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "AI 일정 생성 호출 한도를 초과했습니다. 잠시 후 다시 시도해 주세요."),
    AI_SAVED_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "저장된 AI 일정은 여행방당 최대 3개까지 보관할 수 있습니다."),
    AI_ITINERARY_NOT_FOUND(HttpStatus.NOT_FOUND, "AI 추천 일정을 찾을 수 없습니다."),
    AI_GENERATION_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "AI 일정 생성 시간이 초과되었습니다. 잠시 후 다시 시도해 주세요."),
    AI_GENERATION_FAILED(HttpStatus.BAD_GATEWAY, "AI 추천 일정 생성 중 오류가 발생했습니다. 잠시 후 다시 시도해 주세요.");

    private final HttpStatus status;
    private final String message;
}
