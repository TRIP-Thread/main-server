package com.tripthread.domain.place.dto;

import com.tripthread.domain.place.enums.PlaceCategory;
import java.math.BigDecimal;

public record PlaceSeed(
        String externalId, String name, String region, PlaceCategory category, String address,
        BigDecimal latitude, BigDecimal longitude, String thumbnailUrl
) {}
