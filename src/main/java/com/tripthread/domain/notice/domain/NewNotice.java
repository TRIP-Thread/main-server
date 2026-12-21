package com.tripthread.domain.notice.domain;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public class NewNotice {

    private Long id;
    private final long authorId;
    private final String title;
    private final String content;
}
