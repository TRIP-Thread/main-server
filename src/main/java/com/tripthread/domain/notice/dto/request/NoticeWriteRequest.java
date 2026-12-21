package com.tripthread.domain.notice.dto.request;

import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.CodePointLength;

public record NoticeWriteRequest(
        @NotBlank(message = "제목은 필수입니다.")
        @CodePointLength(max = 200, message = "제목은 200자 이하로 입력해 주세요.")
        String title,

        @NotBlank(message = "본문은 필수입니다.")
        String content
) {
}
