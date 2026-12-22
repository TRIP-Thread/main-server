package com.tripthread.domain.ai.service;

import com.tripthread.domain.ai.dto.AiItinerarySnapshot.Placement;
import com.tripthread.domain.ai.dto.GeneratedItinerary;
import com.tripthread.domain.ai.dto.response.AiItineraryDetailResponse;
import com.tripthread.domain.ai.mapper.AiGenerationMapper;
import com.tripthread.domain.ai.mapper.AiGenerationMapper.NewCall;
import com.tripthread.domain.ai.mapper.AiGenerationMapper.NewDraft;
import com.tripthread.domain.ai.mapper.AiItineraryMapper;
import com.tripthread.domain.plan.dto.response.PlanPlace;
import com.tripthread.domain.plan.dto.response.PlanResponse;
import com.tripthread.domain.plan.service.PlanService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.service.UserService;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@RequiredArgsConstructor
class AiGenerationTransactions {

    static final int FAILURE_TIMEOUT_SECONDS = 2;

    private final TripService trips;
    private final UserService users;
    private final PlanService plans;
    private final AiItineraryService snapshots;
    private final AiItineraryManagementService management;
    private final AiItineraryMapper itineraries;
    private final AiGenerationMapper mapper;
    private final PlatformTransactionManager transactionManager;

    @Transactional(isolation = Isolation.READ_COMMITTED, timeout = 30)
    GenerationRun start(Long tripId, Long userId, Long baseId, String prompt, String model, long startedAt) {
        // 탈퇴와 동일한 잠금 순서. 다른 방에서 대기한 요청도 직전 커밋을 읽도록 READ_COMMITTED를 사용한다.
        trips.requireActiveMemberForUpdate(tripId, userId);
        users.lockAuthAccountById(userId).filter(account -> !account.withdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.COMMON_UNAUTHORIZED));
        List<Placement> base = baseId == null ? List.of() : snapshots.getItinerarySnapshot(tripId, baseId).places();
        PlanResponse plan = plans.getPlan(tripId, userId);
        Set<Long> ids = GenerationRun.places(plan).map(PlanPlace::placeId).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            throw new BusinessException(ErrorCode.AI_NO_REGISTERED_PLACES);
        }

        LocalDateTime now = mapper.nowInSeoul();
        mapper.expireRunning(tripId, now.minusSeconds(GenerationRun.RUNNING_TTL_SECONDS));
        if (mapper.hasRunning(tripId)) {
            throw new BusinessException(ErrorCode.AI_CONCURRENT_GENERATION);
        }
        // DATETIME은 초 단위다. 최근 60초 (now - 60s, now] 및 KST 자정 이후의 모든 시도를 집계한다.
        if (mapper.countSince(userId, now.minusSeconds(59)) >= 5
                || mapper.countSince(userId, now.toLocalDate().atStartOfDay()) >= 20) {
            throw new BusinessException(ErrorCode.AI_RATE_LIMIT_EXCEEDED);
        }
        var call = new NewCall(tripId, userId, model, now);
        mapper.insertCall(call);
        List<Placement> registered = base.stream().filter(place -> ids.contains(place.placeId())).toList();
        return new GenerationRun(call.getId(), userId, baseId, registered, prompt, plan, model, startedAt);
    }

    AiItineraryDetailResponse complete(GenerationRun run, GeneratedItinerary result) {
        // 잠금 대기에도 모델 호출 후 남은 시간만 할당한다. JDBC 제한은 초 단위이므로 커밋 전에도 확인한다.
        var transaction = new TransactionTemplate(transactionManager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        transaction.setTimeout((int) Math.ceilDiv(run.remaining().toNanos(), 1_000_000_000L));
        return transaction.execute(status -> saveDraft(run, result));
    }

    private AiItineraryDetailResponse saveDraft(GenerationRun run, GeneratedItinerary result) {
        trips.requireActiveMemberForUpdate(run.tripId(), run.userId());
        run.remaining();
        if (run.baseId() != null && itineraries.selectById(run.tripId(), run.baseId()).isEmpty()) {
            throw new BusinessException(ErrorCode.AI_ITINERARY_NOT_FOUND);
        }
        run.checkCurrent(plans.getPlan(run.tripId(), run.userId()));
        var draft = new NewDraft(run.tripId(), run.userId(), run.baseId(), run.prompt(), run.plan().totalDays(),
                result.title(), result.summaryReason());
        mapper.insertDraft(draft);
        if (mapper.insertVisits(draft.getId(), result.visits()) != result.visits().size()) {
            throw new BusinessException(ErrorCode.AI_GENERATION_FAILED);
        }
        var detail = management.getItinerary(run.tripId(), run.userId(), draft.getId());
        if (mapper.succeed(run.callId(), run.durationMillis(), GenerationRun.RUNNING_TTL_SECONDS) != 1) {
            throw new BusinessException(ErrorCode.AI_GENERATION_TIMEOUT);
        }
        run.remaining();
        return detail;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, timeout = FAILURE_TIMEOUT_SECONDS)
    void fail(GenerationRun run, ErrorCode error) {
        // 이미 다른 요청이 고아 로그를 만료했다면 상태를 되돌리지 않는다.
        mapper.fail(run.callId(), run.durationMillis(), error == ErrorCode.AI_GENERATION_TIMEOUT, error.name());
    }
}
