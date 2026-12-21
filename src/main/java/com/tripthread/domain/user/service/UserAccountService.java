package com.tripthread.domain.user.service;

import com.tripthread.domain.user.dto.response.NicknameResponse;
import com.tripthread.domain.user.dto.response.ProfileImageResponse;
import org.springframework.web.multipart.MultipartFile;

public interface UserAccountService {

    NicknameResponse updateNickname(long userId, String nickname);

    ProfileImageResponse updateProfileImage(long userId, MultipartFile image);

    ProfileImageResponse deleteProfileImage(long userId);

    void withdraw(long userId, String currentPassword);
}
