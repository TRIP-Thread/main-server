package com.tripthread.domain.ai.controller;

import com.tripthread.domain.ai.dto.request.GenerateAiItineraryRequest;
import com.tripthread.domain.ai.dto.request.RegenerateAiItineraryRequest;
import com.tripthread.domain.ai.dto.response.AiItineraryDetailResponse;
import com.tripthread.domain.ai.service.AiItineraryGenerationService;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.error.ErrorResponse;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.security.AuthPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.exc.StreamReadException;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/trips/{tripId}/ai-itineraries")
@Tag(name = "AI 추천 일정")
public class AiItineraryGenerationController {

    private final AiItineraryGenerationService service;

    @PostMapping("/generate")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "AI 추천 일정 생성", description = "등록 장소로 새 초안을 만듭니다. 추가 요청은 선택이며 최대 500자입니다.")
    public ApiResponse<AiItineraryDetailResponse> generate(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @Valid @RequestBody(required = false) GenerateAiItineraryRequest request
    ) {
        String prompt = request == null ? null : request.userPrompt();
        return ApiResponse.ok(service.generate(tripId, principal.userId(), null, prompt));
    }

    @PostMapping("/{aiItineraryId}/regenerate")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "AI 추천 일정 재생성", description = "원본을 유지하고 새 초안을 만듭니다. 추가 요청은 필수이며 최대 500자입니다.")
    public ApiResponse<AiItineraryDetailResponse> regenerate(
            @AuthenticationPrincipal AuthPrincipal principal,
            @PathVariable Long tripId,
            @PathVariable Long aiItineraryId,
            @Valid @RequestBody RegenerateAiItineraryRequest request
    ) {
        return ApiResponse.ok(service.generate(tripId, principal.userId(), aiItineraryId, request.userPrompt()));
    }

    // 역직렬화 예외 메시지에 요청 원문이 포함될 수 있어 기록하지 않는다.
    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    ErrorResponse invalidBody(HttpMessageNotReadableException ex) {
        return ErrorResponse.of(ex.getMostSpecificCause() instanceof StreamReadException
                ? ErrorCode.COMMON_BAD_REQUEST : ErrorCode.COMMON_INVALID_INPUT);
    }
}
