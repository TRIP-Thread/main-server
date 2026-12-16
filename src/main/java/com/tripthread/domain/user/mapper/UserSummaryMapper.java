package com.tripthread.domain.user.mapper;

import com.tripthread.domain.user.dto.response.UserSummary;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface UserSummaryMapper {

    UserSummary findActiveById(Long userId);
}
