package com.tripthread.domain.feed.service;

import com.tripthread.domain.feed.mapper.PostWithdrawalMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PostWithdrawalServiceImpl implements PostWithdrawalService {

    private final PostWithdrawalMapper postWithdrawalMapper;

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void deletePostsOnWithdraw(long authorId) {
        postWithdrawalMapper.softDeleteByAuthorId(authorId);
    }
}
