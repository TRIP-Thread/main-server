package com.tripthread.domain.feed.dto.response;

public record PostLikeResponse(long postId, boolean liked, long likeCount) {
}
