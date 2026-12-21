package com.tripthread.domain.place.dto;

import com.tripthread.domain.place.enums.PlaceCategory;

public record SeedPlace(long id, String name, PlaceCategory category, String address, String description,
                        double latitude, double longitude, String thumbnailUrl) {
}
