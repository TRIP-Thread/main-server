package com.tripthread.domain.feed.mapper;

import com.tripthread.domain.feed.domain.InitialFeedPlan.Image;
import com.tripthread.domain.place.dto.SeedPlace;
import java.util.List;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.context.annotation.Profile;

@Mapper
@Profile("bootstrap")
public interface InitialFeedMapper {
    @Getter
    @RequiredArgsConstructor
    class NewPost {
        @Setter private Long id;
        private final String content;
        private final String mode;
    }

    List<Image> selectAiImages();

    void insertPost(NewPost post);

    int insertImages(@Param("postId") long postId, @Param("places") List<SeedPlace> places);
}
