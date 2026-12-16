package com.tripthread.domain.user.service;

import com.tripthread.domain.user.dto.response.UserSummary;

public interface UserSummaryService {

    UserSummary getActiveSummary(Long userId);
}
