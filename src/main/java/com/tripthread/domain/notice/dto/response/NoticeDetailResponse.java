package com.tripthread.domain.notice.dto.response;

import java.time.OffsetDateTime;

public record NoticeDetailResponse(
        long noticeId,
        String title,
        String content,
        long authorId,
        String authorNickname,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
