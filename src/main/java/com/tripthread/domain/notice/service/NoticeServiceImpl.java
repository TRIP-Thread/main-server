package com.tripthread.domain.notice.service;

import com.tripthread.domain.notice.domain.NewNotice;
import com.tripthread.domain.notice.dto.request.NoticeWriteRequest;
import com.tripthread.domain.notice.dto.response.NoticeDetailResponse;
import com.tripthread.domain.notice.dto.response.NoticeListItem;
import com.tripthread.domain.notice.mapper.NoticeMapper;
import com.tripthread.domain.notice.mapper.NoticeMapper.NoticeDetailRow;
import com.tripthread.domain.user.dto.UserAuthAccount;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.domain.user.service.UserService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.response.PageResponse;
import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class NoticeServiceImpl implements NoticeService {

    private static final int MAX_PAGE_SIZE = 50;
    private static final int MYSQL_TEXT_MAX_BYTES = 65_535;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final NoticeMapper noticeMapper;
    private final UserService userService;

    @Override
    public PageResponse<NoticeListItem> findNotices(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT);
        }
        long offset = (long) page * size;
        long total = noticeMapper.countNotices();
        if (offset >= total) {
            return PageResponse.of(List.of(), page, size, total);
        }
        List<NoticeListItem> items = noticeMapper.selectNotices(offset, size).stream()
                .map(row -> new NoticeListItem(row.noticeId(), row.title(), row.authorNickname(),
                        row.createdAt().atZone(KST).toOffsetDateTime(), row.updatedAt().atZone(KST).toOffsetDateTime()))
                .toList();
        return PageResponse.of(items, page, size, total);
    }

    @Override
    public NoticeDetailResponse getNotice(long noticeId) {
        NoticeDetailRow row = noticeMapper.selectNoticeById(noticeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOTICE_NOT_FOUND));
        return new NoticeDetailResponse(
                row.noticeId(), row.title(), row.content(), row.authorId(), row.authorNickname(),
                row.createdAt().atZone(KST).toOffsetDateTime(), row.updatedAt().atZone(KST).toOffsetDateTime());
    }

    @Override
    @Transactional
    public NoticeDetailResponse createNotice(long userId, NoticeWriteRequest request) {
        validateContentSize(request.content());
        requireActiveAdmin(userId);
        NewNotice notice = NewNotice.builder()
                .authorId(userId)
                .title(request.title())
                .content(request.content())
                .build();
        if (noticeMapper.insertNotice(notice) != 1 || notice.getId() == null) {
            throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR);
        }
        return getNotice(notice.getId());
    }

    @Override
    @Transactional
    public NoticeDetailResponse updateNotice(long userId, long noticeId, NoticeWriteRequest request) {
        validateContentSize(request.content());
        requireActiveAdmin(userId);
        // 동일 내용 수정은 JDBC 설정에 따라 영향 행이 0일 수 있어 재조회로 존재 여부를 판단한다.
        noticeMapper.updateNotice(noticeId, request.title(), request.content());
        return getNotice(noticeId);
    }

    @Override
    @Transactional
    public void deleteNotice(long userId, long noticeId) {
        requireActiveAdmin(userId);
        if (noticeMapper.deleteNotice(noticeId) == 0) {
            throw new BusinessException(ErrorCode.NOTICE_NOT_FOUND);
        }
    }

    private void requireActiveAdmin(long userId) {
        UserAuthAccount account = userService.lockAuthAccountById(userId)
                .filter(user -> !user.withdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMON_UNAUTHORIZED));
        if (account.role() != UserRole.ADMIN) {
            throw new BusinessException(ErrorCode.COMMON_FORBIDDEN);
        }
    }

    private static void validateContentSize(String content) {
        if (content.length() > MYSQL_TEXT_MAX_BYTES
                || content.getBytes(StandardCharsets.UTF_8).length > MYSQL_TEXT_MAX_BYTES) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT, "본문은 UTF-8 기준 65,535바이트 이하로 입력해 주세요.");
        }
    }
}
