package com.tripthread.domain.invitation.mapper;

import com.tripthread.domain.invitation.domain.TripInvitation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface InvitationMapper {

    boolean existsPending(@Param("tripId") Long tripId, @Param("inviteeUserId") Long inviteeUserId);

    void insert(TripInvitation invitation);
}
