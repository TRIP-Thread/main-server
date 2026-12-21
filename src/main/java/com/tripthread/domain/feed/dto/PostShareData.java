package com.tripthread.domain.feed.dto;

import com.tripthread.domain.place.dto.PlaceSummary;
import java.util.List;

public record PostShareData(
        Long postId,
        boolean deleted,
        String authorNickname,
        String contentPreview,
        String thumbnailUrl,
        List<PlaceSummary> places
) {
    public PostShareData {
        places = List.copyOf(places);
    }

    public List<Long> placeIds() {
        return places.stream().map(PlaceSummary::placeId).toList();
    }
}
