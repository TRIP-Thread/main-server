package com.tripthread.domain.notice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.tripthread.domain.notice.domain.NewNotice;
import com.tripthread.domain.notice.dto.request.NoticeWriteRequest;
import com.tripthread.domain.notice.dto.response.NoticeDetailResponse;
import com.tripthread.domain.notice.mapper.NoticeMapper;
import com.tripthread.domain.notice.mapper.NoticeMapper.NoticeDetailRow;
import com.tripthread.domain.notice.mapper.NoticeMapper.NoticeListRow;
import com.tripthread.domain.user.dto.UserAuthAccount;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.domain.user.service.UserService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class NoticeServiceImplTest {

    private static final LocalDateTime TIME = LocalDateTime.parse("2026-12-11T09:00:00");
    private static final NoticeWriteRequest REQUEST = new NoticeWriteRequest("점검", "안내");

    @Mock private NoticeMapper mapper;
    @Mock private UserService userService;
    @InjectMocks private NoticeServiceImpl service;

    @ParameterizedTest
    @CsvSource({"-1,20", "0,0", "0,-1", "0,51"})
    void rejectsOutOfRangePagingBeforeQuery(int page, int size) {
        expectError(ErrorCode.COMMON_INVALID_INPUT, () -> service.findNotices(page, size));
        verifyNoInteractions(mapper);
    }

    @Test
    void pagesAtMaximumSizeAndConvertsSeoulTime() {
        when(mapper.countNotices()).thenReturn(51L);
        when(mapper.selectNotices(50, 50)).thenReturn(List.of(new NoticeListRow(3, "점검", "관리자", TIME, TIME)));

        var result = service.findNotices(1, 50);
        assertThat(result.totalPages()).isEqualTo(2);
        assertThat(result.hasNext()).isFalse();
        assertThat(result.items()).singleElement().satisfies(item -> {
            assertThat(item.noticeId()).isEqualTo(3);
            assertThat(item.createdAt()).isEqualTo("2026-12-11T09:00:00+09:00");
        });
    }

    @Test
    void skipsOutOfRangeQueryWithoutOffsetOverflow() {
        when(mapper.countNotices()).thenReturn(1L);
        var result = service.findNotices(Integer.MAX_VALUE, 50);
        assertThat(result.items()).isEmpty();
        assertThat(result.hasNext()).isFalse();
        verify(mapper).countNotices();
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void returnsAllDetailFieldsWithSeoulOffset() {
        when(mapper.selectNoticeById(12)).thenReturn(Optional.of(
                new NoticeDetailRow(12, "점검", "안내", 7, "관리자", TIME, TIME.plusHours(1))));

        assertThat(service.getNotice(12)).isEqualTo(new NoticeDetailResponse(
                12, "점검", "안내", 7, "관리자", OffsetDateTime.parse("2026-12-11T09:00:00+09:00"),
                OffsetDateTime.parse("2026-12-11T10:00:00+09:00")));
        verifyNoInteractions(userService);
    }

    @Test
    void insertsAtTextByteLimitAndReadsBackGeneratedId() {
        account(UserRole.ADMIN, false);
        String content = "가".repeat(21_845);
        when(mapper.insertNotice(any(NewNotice.class))).thenAnswer(invocation -> {
            NewNotice notice = invocation.getArgument(0);
            assertThat(notice.getAuthorId()).isEqualTo(7);
            assertThat(notice.getTitle()).isEqualTo("점검");
            assertThat(notice.getContent()).isEqualTo(content);
            ReflectionTestUtils.setField(notice, "id", 42L);
            return 1;
        });
        when(mapper.selectNoticeById(42)).thenReturn(Optional.of(
                new NoticeDetailRow(42, "점검", content, 7, "관리자", TIME, TIME)));

        var created = service.createNotice(7, new NoticeWriteRequest("점검", content));
        var timestamp = OffsetDateTime.parse("2026-12-11T09:00:00+09:00");
        assertThat(created).isEqualTo(new NoticeDetailResponse(42, "점검", content, 7, "관리자", timestamp, timestamp));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void failsWhenInsertAffectsNoRowsOrGeneratesNoId(int rows) {
        account(UserRole.ADMIN, false);
        when(mapper.insertNotice(any(NewNotice.class))).thenAnswer(invocation -> {
            NewNotice notice = invocation.getArgument(0);
            ReflectionTestUtils.setField(notice, "id", rows == 0 ? 42L : null);
            return rows;
        });
        expectError(ErrorCode.COMMON_INTERNAL_ERROR, () -> service.createNotice(7, REQUEST));
        verifyNoMoreInteractions(mapper);
    }

    @Test
    void deletesExistingNoticeAsAdmin() {
        account(UserRole.ADMIN, false);
        when(mapper.deleteNotice(12)).thenReturn(1);
        service.deleteNotice(7, 12);
        verify(mapper).deleteNotice(12);
    }

    @Test
    void missingAccountCannotWrite() {
        when(userService.lockAuthAccountById(7)).thenReturn(Optional.empty());
        expectError(ErrorCode.COMMON_UNAUTHORIZED, () -> service.createNotice(7, REQUEST));
        verifyNoInteractions(mapper);
    }

    @Test
    void rejectsWithdrawnOrDemotedAdminEvenWithPreviouslyIssuedToken() {
        account(UserRole.ADMIN, true);
        expectError(ErrorCode.COMMON_UNAUTHORIZED, () -> service.createNotice(7, REQUEST));
        expectError(ErrorCode.COMMON_UNAUTHORIZED, () -> service.updateNotice(7, 12, REQUEST));
        expectError(ErrorCode.COMMON_UNAUTHORIZED, () -> service.deleteNotice(7, 12));
        account(UserRole.USER, false);
        expectError(ErrorCode.COMMON_FORBIDDEN, () -> service.createNotice(7, REQUEST));
        expectError(ErrorCode.COMMON_FORBIDDEN, () -> service.updateNotice(7, 12, REQUEST));
        expectError(ErrorCode.COMMON_FORBIDDEN, () -> service.deleteNotice(7, 12));
        verifyNoInteractions(mapper);
    }

    @Test
    void rejectsContentExceedingMysqlTextCapacityInUtf8() {
        var tooLarge = new NoticeWriteRequest("점검", "가".repeat(21_846));
        expectError(ErrorCode.COMMON_INVALID_INPUT, () -> service.createNotice(7, tooLarge));
        expectError(ErrorCode.COMMON_INVALID_INPUT, () -> service.updateNotice(7, 12, tooLarge));
        verifyNoInteractions(userService, mapper);
    }

    @Test
    void missingReadUpdateAndDeleteReturnNoticeNotFound() {
        account(UserRole.ADMIN, false);
        expectError(ErrorCode.NOTICE_NOT_FOUND, () -> service.getNotice(12));
        expectError(ErrorCode.NOTICE_NOT_FOUND, () -> service.updateNotice(7, 12, REQUEST));
        expectError(ErrorCode.NOTICE_NOT_FOUND, () -> service.deleteNotice(7, 12));
    }

    @Test
    void unchangedUpdateStillReturnsExistingNotice() {
        account(UserRole.ADMIN, false);
        when(mapper.updateNotice(12, "점검", "안내")).thenReturn(0);
        when(mapper.selectNoticeById(12)).thenReturn(Optional.of(
                new NoticeDetailRow(12, "점검", "안내", 3, "원작성자", TIME, TIME)));

        var result = service.updateNotice(7, 12, REQUEST);
        assertThat(result.authorId()).isEqualTo(3);
        assertThat(result.updatedAt()).isEqualTo("2026-12-11T09:00:00+09:00");
    }

    private void account(UserRole role, boolean withdrawn) {
        when(userService.lockAuthAccountById(7)).thenReturn(Optional.of(
                new UserAuthAccount(7, "admin@example.test", "fixture", "관리자", null, role, withdrawn)));
    }

    private static void expectError(ErrorCode code, ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOfSatisfying(BusinessException.class,
                ex -> assertThat(ex.getErrorCode()).isEqualTo(code));
    }
}
