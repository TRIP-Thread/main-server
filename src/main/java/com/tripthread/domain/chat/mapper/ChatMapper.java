package com.tripthread.domain.chat.mapper;

import com.tripthread.domain.chat.domain.StoredChatMessage;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ChatMapper {
    void insertText(StoredChatMessage message);

    void insertShare(StoredChatMessage message);

    ChatMessageRow selectById(Long messageId);

    List<ChatMessageRow> selectHistory(
            @Param("tripId") Long tripId, @Param("boundary") Long boundary,
            @Param("before") Long before, @Param("limit") int limit
    );

    Long selectLatestVisibleId(@Param("tripId") Long tripId, @Param("boundary") Long boundary);
}
