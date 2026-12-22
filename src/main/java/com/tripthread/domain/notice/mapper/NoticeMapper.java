package com.tripthread.domain.notice.mapper;

import com.tripthread.domain.notice.domain.NewNotice;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface NoticeMapper {

    long countNotices();

    List<NoticeListRow> selectNotices(@Param("offset") long offset, @Param("size") int size);

    Optional<NoticeDetailRow> selectNoticeById(long noticeId);

    int insertNotice(NewNotice notice);

    int updateNotice(@Param("noticeId") long noticeId, @Param("title") String title, @Param("content") String content);

    int deleteNotice(long noticeId);

    record NoticeListRow(long noticeId, String title, String authorNickname,
                         LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    record NoticeDetailRow(long noticeId, String title, String content, long authorId, String authorNickname,
                           LocalDateTime createdAt, LocalDateTime updatedAt) {
    }
}
