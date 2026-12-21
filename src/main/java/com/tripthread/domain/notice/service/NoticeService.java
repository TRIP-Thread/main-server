package com.tripthread.domain.notice.service;

import com.tripthread.domain.notice.dto.request.NoticeWriteRequest;
import com.tripthread.domain.notice.dto.response.NoticeDetailResponse;
import com.tripthread.domain.notice.dto.response.NoticeListItem;
import com.tripthread.global.response.PageResponse;

public interface NoticeService {

    PageResponse<NoticeListItem> findNotices(int page, int size);

    NoticeDetailResponse getNotice(long noticeId);

    NoticeDetailResponse createNotice(long userId, NoticeWriteRequest request);

    NoticeDetailResponse updateNotice(long userId, long noticeId, NoticeWriteRequest request);

    void deleteNotice(long userId, long noticeId);
}
