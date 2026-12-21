package com.tripthread.domain.feed.service;

import com.tripthread.domain.feed.dto.request.CreatePostRequest;
import com.tripthread.domain.feed.dto.response.PostDetailResponse;
import com.tripthread.domain.feed.dto.response.PostLikeResponse;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;

public interface FeedCommandService {

    PostDetailResponse createPost(long userId, CreatePostRequest request, List<MultipartFile> images);

    PostDetailResponse updatePost(long userId, long postId, String content);

    void deletePost(long userId, long postId);

    PostLikeResponse likePost(long userId, long postId);

    PostLikeResponse unlikePost(long userId, long postId);
}
