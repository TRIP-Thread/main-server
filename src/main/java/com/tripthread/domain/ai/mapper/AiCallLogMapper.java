package com.tripthread.domain.ai.mapper;

import com.tripthread.domain.ai.enums.AiCallType;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.springframework.context.annotation.Profile;

@Mapper
@Profile("bootstrap")
public interface AiCallLogMapper {
    @Getter
    @RequiredArgsConstructor
    class NewCall {
        @Setter private Long id;
        private final AiCallType type;
        private final String model;
    }

    void insert(NewCall call);

    int finish(@Param("id") long id, @Param("status") String status, @Param("model") String model,
               @Param("duration") int durationMs, @Param("reason") String reason);
}
