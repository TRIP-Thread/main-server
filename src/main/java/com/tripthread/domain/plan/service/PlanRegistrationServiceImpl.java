package com.tripthread.domain.plan.service;

import com.tripthread.domain.plan.dto.response.PlanPlaceRegistration;
import com.tripthread.domain.plan.mapper.PlanRegistrationMapper;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlanRegistrationServiceImpl implements PlanRegistrationService {
    private final PlanRegistrationMapper mapper;

    @Override
    public Map<Long, PlanPlaceRegistration> getRegistrations(Long tripId, List<Long> placeIds) {
        if (placeIds.isEmpty()) {
            return Map.of();
        }
        return mapper.selectRegistrations(tripId, placeIds).stream()
                .collect(Collectors.toMap(PlanPlaceRegistration::placeId, Function.identity()));
    }
}
