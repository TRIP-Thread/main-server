package com.tripthread.domain.notice.domain;

import lombok.Builder;
import lombok.Getter;

@Getter
public class NewNotice {

    private Long id;
    private final long authorId;
    private final String title;
    private final String content;

    @Builder
    private NewNotice(long authorId, String title, String content) {
        this.authorId = authorId;
        this.title = title;
        this.content = content;
    }
}
