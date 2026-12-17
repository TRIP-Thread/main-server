package com.tripthread.domain.invitation.mapper;

import com.tripthread.domain.invitation.domain.TripInvitation;
import com.tripthread.domain.invitation.enums.InvitationListScope;
import com.tripthread.domain.invitation.enums.InvitationStatus;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface InvitationMapper {

    boolean existsPending(@Param("tripId") Long tripId, @Param("inviteeUserId") Long inviteeUserId);

    void insert(TripInvitation invitation);

    TripInvitation findById(Long invitationId);

    InvitationStatus findStatusForUpdate(Long invitationId);

    int updatePendingResponse(
            @Param("invitationId") Long invitationId,
            @Param("status") InvitationStatus status,
            @Param("respondedAt") LocalDateTime respondedAt
    );

    long countVisible(@Param("userId") Long userId, @Param("scope") InvitationListScope scope);

    List<InvitationListRow> selectVisiblePage(
            @Param("userId") Long userId,
            @Param("scope") InvitationListScope scope,
            @Param("offset") long offset,
            @Param("size") int size
    );

    List<PendingInvitationRow> selectPendingByTripId(Long tripId);
}
