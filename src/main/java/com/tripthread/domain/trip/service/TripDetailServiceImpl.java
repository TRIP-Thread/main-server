package com.tripthread.domain.trip.service;

import com.tripthread.domain.invitation.service.InvitationService;
import com.tripthread.domain.trip.domain.Trip;
import com.tripthread.domain.trip.dto.response.TripDetailResponse;
import com.tripthread.domain.trip.mapper.TripMemberMapper;
import java.time.ZoneId;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TripDetailServiceImpl implements TripDetailService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final TripService tripService;
    private final TripMemberMapper tripMemberMapper;
    private final InvitationService invitationService;

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TripDetailResponse getTripDetail(Long tripId, Long userId) {
        Trip trip = tripService.requireActiveMember(tripId, userId);
        List<TripDetailResponse.Member> members = tripMemberMapper.selectActiveMembers(tripId).stream()
                .map(member -> new TripDetailResponse.Member(
                        member.userId(), member.nickname(), member.profileImageUrl(),
                        member.joinedAt().atZone(KST).toOffsetDateTime()
                ))
                .toList();
        return TripDetailResponse.from(trip, members, invitationService.findPendingInvitationsByTrip(tripId));
    }
}
