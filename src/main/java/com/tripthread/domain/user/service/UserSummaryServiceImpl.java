package com.tripthread.domain.user.service;

import com.tripthread.domain.user.dto.response.UserSummary;
import com.tripthread.domain.user.mapper.UserSummaryMapper;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class UserSummaryServiceImpl implements UserSummaryService {

    private final UserSummaryMapper userSummaryMapper;

    @Override
    public UserSummary getActiveSummary(Long userId) {
        UserSummary summary = userSummaryMapper.findActiveById(userId);
        if (summary == null) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
        return summary;
    }
}
