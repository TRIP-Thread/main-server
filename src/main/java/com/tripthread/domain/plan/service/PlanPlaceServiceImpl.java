package com.tripthread.domain.plan.service;

import com.tripthread.domain.plan.mapper.PlanPlaceMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PlanPlaceServiceImpl implements PlanPlaceService {

    private final PlanPlaceMapper planPlaceMapper;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void movePlacesOutsidePeriodToCandidates(Long tripId, long totalDays) {
        planPlaceMapper.movePlacesOutsidePeriodToCandidates(tripId, totalDays);
    }
}
