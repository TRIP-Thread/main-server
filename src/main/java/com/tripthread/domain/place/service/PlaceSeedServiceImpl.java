package com.tripthread.domain.place.service;

import com.tripthread.domain.place.dto.PlaceSeed;
import com.tripthread.domain.place.mapper.PlaceSeedMapper;
import com.tripthread.domain.place.mapper.PlaceSeedMapper.PlaceId;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PlaceSeedServiceImpl implements PlaceSeedService {

    private static final int BATCH_SIZE = 100;

    private final PlaceSeedMapper mapper;

    @Override
    @Transactional
    public Map<String, Long> applyBasicPlaces(List<PlaceSeed> places) {
        if (places.isEmpty()) {
            return Map.of();
        }
        for (int start = 0; start < places.size(); start += BATCH_SIZE) {
            mapper.insertOrUpdatePlaces(places.subList(start, Math.min(start + BATCH_SIZE, places.size())));
        }
        List<String> ids = places.stream().map(PlaceSeed::externalId).toList();
        var saved = mapper.selectPlaceIdsByExternalIds(ids).stream()
                .collect(Collectors.toUnmodifiableMap(PlaceId::externalId, PlaceId::id));
        if (saved.size() != ids.size() || !saved.keySet().containsAll(ids)) {
            throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR, "장소 저장 결과가 대상 ID와 일치하지 않습니다.");
        }
        return saved;
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> findDescribedIds(List<String> externalIds) {
        return externalIds.isEmpty() ? Set.of() : mapper.selectDescribedExternalIds(externalIds);
    }

    @Override
    @Transactional
    public void applyDescription(String externalId, String description) {
        if (description == null || description.isBlank()) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT, "빈 소개문은 저장할 수 없습니다.");
        }
        if (mapper.updateMissingDescription(externalId, description) == 0
                && !mapper.selectDescribedExternalIds(List.of(externalId)).contains(externalId)) {
            throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR, "소개문 저장 대상 누락 또는 갱신 실패: " + externalId);
        }
    }
}
