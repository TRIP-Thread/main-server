package com.tripthread.domain.trip.controller;

import com.tripthread.domain.trip.dto.request.CreateTripRequest;
import com.tripthread.domain.trip.dto.response.CreateTripResponse;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.global.response.ApiResponse;
import com.tripthread.global.security.AuthPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/trips")
public class TripController {

    private final TripService tripService;

    @PostMapping
    public ResponseEntity<ApiResponse<CreateTripResponse>> createTrip(
            @AuthenticationPrincipal AuthPrincipal principal,
            @Valid @RequestBody CreateTripRequest request
    ) {
        CreateTripResponse response = tripService.createTrip(principal.userId(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(response));
    }
}
