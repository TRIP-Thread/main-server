package com.tripthread.domain.feed.service;

import com.tripthread.domain.feed.domain.InitialFeedPlan;
import com.tripthread.domain.feed.domain.InitialFeedPlan.Image;
import com.tripthread.domain.feed.domain.InitialFeedPlan.Slot;
import com.tripthread.domain.feed.mapper.InitialFeedMapper;
import com.tripthread.domain.feed.mapper.InitialFeedMapper.NewPost;
import com.tripthread.domain.place.dto.SeedPlace;
import com.tripthread.domain.place.service.PlaceAiSeedService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("bootstrap")
@RequiredArgsConstructor
public class InitialFeedServiceImpl implements InitialFeedService {
    private final InitialFeedMapper mapper;
    private final PlaceAiSeedService places;

    @Override
    @Transactional(readOnly = true)
    public List<Image> findExistingAiFeeds() {
        return mapper.selectAiImages();
    }

    @Override
    @Transactional
    public boolean saveInitialFeed(Slot slot, List<SeedPlace> selection, String content) {
        if (content == null || content.isBlank() || content.codePointCount(0, content.length()) > 1000) {
            throw new BusinessException(ErrorCode.COMMON_INVALID_INPUT, "피드 본문 오류");
        }
        places.lockFeedSelection(selection);
        var plan = new InitialFeedPlan(places.findFeedCandidates(), mapper.selectAiImages());
        if (!plan.reserve(slot, selection)) {
            return false;
        }
        var post = new NewPost(content, selection.size() == 1 ? "SINGLE" : "MULTI");
        mapper.insertPost(post);
        if (mapper.insertImages(post.getId(), selection) != selection.size()) {
            throw new BusinessException(ErrorCode.COMMON_INTERNAL_ERROR, "피드 이미지 저장 수 불일치");
        }
        return true;
    }
}
