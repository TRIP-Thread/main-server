package com.tripthread.domain.notice.dto.response;

import java.time.OffsetDateTime;

public record NoticeListItem(
        long noticeId,
        String title,
        String authorNickname,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
