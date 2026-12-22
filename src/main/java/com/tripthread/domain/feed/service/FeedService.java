package com.tripthread.domain.feed.service;

import com.tripthread.domain.feed.dto.PostShareData;
import com.tripthread.domain.feed.dto.response.PostDetailResponse;
import com.tripthread.domain.feed.dto.response.PostSummaryResponse;
import com.tripthread.global.response.PageResponse;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

public interface FeedService {

    PageResponse<PostSummaryResponse> findPosts(long userId, int page, int size);

    PostDetailResponse getPost(long userId, long postId);

    /**
     * 미존재 시 null, 삭제·작성자 탈퇴 시 deleted=true와 빈 places를 반환한다.
     * 신규 공유는 공개 게시물의 placeIds()를 사진 순서대로 저장한다.
     */
    @Nullable PostShareData getPostShareData(Long postId);

    /**
     * 미존재 ID는 결과에서 제외한다. 과거 메시지의 장소는 채팅에 저장된 참조를 사용한다.
     */
    Map<Long, PostShareData> getPostShareDataByIds(List<Long> postIds);
}
