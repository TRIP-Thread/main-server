package com.tripthread.domain.feed.mapper;

import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface PostWithdrawalMapper {

    void softDeleteByAuthorId(long authorId);
}
