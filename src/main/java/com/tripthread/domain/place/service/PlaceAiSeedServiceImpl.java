package com.tripthread.domain.place.service;

import com.tripthread.domain.place.dto.SeedPlace;
import com.tripthread.domain.place.mapper.PlaceAiSeedMapper;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("bootstrap")
@RequiredArgsConstructor
public class PlaceAiSeedServiceImpl implements PlaceAiSeedService {

    private final PlaceAiSeedMapper mapper;

    @Override
    @Transactional(readOnly = true)
    public List<SeedPlace> findMissingSummaries() {
        return mapper.selectPlaces(true);
    }

    @Override
    @Transactional
    public boolean saveInitialSummary(long placeId, String text, String model) {
        if (mapper.lockPlace(placeId) == null) {
            throw new BusinessException(ErrorCode.PLACE_NOT_FOUND, "요약 대상 장소 누락");
        }
        return mapper.insertMissingSummary(placeId, text, model) == 1;
    }

    @Override
    @Transactional(readOnly = true)
    public List<SeedPlace> findFeedCandidates() {
        return mapper.selectPlaces(false);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockFeedSelection(List<SeedPlace> selection) {
        // 모든 시더가 같은 서귀포시 첫 행을 먼저 잠근 뒤 최신 장소와 피드를 재검사한다.
        if (mapper.lockFeedAnchor() == null) {
            throw new BusinessException(ErrorCode.PLACE_NOT_FOUND, "피드 대상 장소 누락");
        }
        for (SeedPlace place : selection) {
            if (!place.equals(mapper.lockPlace(place.id()))) {
                throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT, "피드 생성 중 장소 정보 변경");
            }
        }
    }
}
