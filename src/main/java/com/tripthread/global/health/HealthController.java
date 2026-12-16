package com.tripthread.global.health;

import com.tripthread.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/health")
@Tag(name = "서버 상태")
public class HealthController {

    @GetMapping
    @Operation(summary = "백엔드 서버 응답 확인", description = "인증 없이 백엔드 서버의 응답 상태를 확인합니다.")
    @SecurityRequirements
    public ResponseEntity<ApiResponse<Map<String, String>>> health() {
        return ResponseEntity.ok(ApiResponse.ok(Map.of(
                "service", "trip-thread-main-server",
                "status", "UP"
        )));
    }
}
