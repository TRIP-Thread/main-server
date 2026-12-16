package com.tripthread.domain.invitation.controller;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.invitation.dto.response.InvitationItem;
import com.tripthread.domain.invitation.dto.response.InvitationResponse;
import com.tripthread.domain.invitation.enums.InvitationStatus;
import com.tripthread.domain.invitation.service.InvitationService;
import com.tripthread.domain.user.dto.response.UserSummary;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.config.CorsProperties;
import com.tripthread.global.config.SecurityConfig;
import com.tripthread.global.error.BusinessException;
import com.tripthread.global.error.ErrorCode;
import com.tripthread.global.response.PageResponse;
import com.tripthread.global.security.CustomAccessDeniedHandler;
import com.tripthread.global.security.CustomAuthenticationEntryPoint;
import com.tripthread.global.security.JwtAuthenticationFilter;
import com.tripthread.global.security.JwtProperties;
import com.tripthread.global.security.JwtTokenProvider;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(InvitationController.class)
@Import({
        SecurityConfig.class, JwtTokenProvider.class, JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class
})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
@ActiveProfiles("test")
class InvitationControllerTest {

    private static final String INVITATIONS_URL = "/api/v1/trips/17/invitations";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private InvitationService invitationService;

    @Test
    void returnsCreatedWithPendingInvitationAndKstTimestamp() throws Exception {
        when(invitationService.sendInvitation(17L, 7L, 42L)).thenReturn(new InvitationItem(
                91L, 17L, "제주 여행", LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 20),
                new UserSummary(7L, "유진", null), new UserSummary(42L, "민지", null),
                InvitationStatus.PENDING, OffsetDateTime.parse("2026-12-14T14:10:00+09:00"), null
        ));

        mockMvc.perform(post(INVITATIONS_URL)
                        .header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"inviteeUserId":42}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.invitationId").value(91))
                .andExpect(jsonPath("$.data.inviter.userId").value(7))
                .andExpect(jsonPath("$.data.invitee.userId").value(42))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.requestedAt").value("2026-12-14T14:10:00+09:00"))
                .andExpect(jsonPath("$.data.respondedAt").value(nullValue()));
    }

    @Test
    void rejectsMissingInviteeId() throws Exception {
        mockMvc.perform(post(INVITATIONS_URL)
                        .header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"));
        verifyNoInteractions(invitationService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"42.5", "\"42\""})
    void rejectsNonIntegerInviteeId(String inviteeId) throws Exception {
        mockMvc.perform(post(INVITATIONS_URL)
                        .header(HttpHeaders.AUTHORIZATION, authorization())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"inviteeUserId":%s}
                                """.formatted(inviteeId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(invitationService);
    }

    @Test
    void receivedInvitationsUseAuthenticatedUserAndDefaultPaging() throws Exception {
        when(invitationService.findReceivedInvitations(7L, 0, 20)).thenReturn(PageResponse.of(List.of(), 0, 20, 0));

        mockMvc.perform(get("/api/v1/invitations/received")
                        .param("userId", "42")
                        .header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(0))
                .andExpect(jsonPath("$.data.hasNext").value(false));
    }

    @Test
    void sentInvitationsPassExplicitPagingToTheService() throws Exception {
        when(invitationService.findSentInvitations(7L, 2, 5)).thenReturn(PageResponse.of(List.of(), 2, 5, 10));

        mockMvc.perform(get("/api/v1/invitations/sent")
                        .param("page", "2")
                        .param("size", "5")
                        .header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(2))
                .andExpect(jsonPath("$.data.size").value(5))
                .andExpect(jsonPath("$.data.totalElements").value(10));
    }

    @ParameterizedTest
    @ValueSource(strings = {"received", "sent"})
    void listingInvitationsRequiresAuthentication(String list) throws Exception {
        mockMvc.perform(get("/api/v1/invitations/{list}", list))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        verifyNoInteractions(invitationService);
    }

    @Test
    void rejectsNonIntegerPagingParameter() throws Exception {
        mockMvc.perform(get("/api/v1/invitations/received")
                        .param("size", "one")
                        .header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(invitationService);
    }

    @Test
    void acceptsInvitationWithoutRequestBody() throws Exception {
        when(invitationService.acceptInvitation(91L, 7L)).thenReturn(new InvitationResponse(
                91L, 17L, InvitationStatus.ACCEPTED, OffsetDateTime.parse("2026-12-14T14:10:00+09:00")
        ));

        mockMvc.perform(post("/api/v1/invitations/{invitationId}/accept", 91)
                        .header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.invitationId").value(91))
                .andExpect(jsonPath("$.data.tripId").value(17))
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.respondedAt").value("2026-12-14T14:10:00+09:00"));
    }

    @Test
    void mapsRepeatedRejectToConflict() throws Exception {
        when(invitationService.rejectInvitation(91L, 7L))
                .thenThrow(new BusinessException(ErrorCode.INV_ALREADY_RESPONDED));

        mockMvc.perform(post("/api/v1/invitations/{invitationId}/reject", 91)
                        .header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INV_ALREADY_RESPONDED"));
    }

    @Test
    void rejectsResponseToDeletedTripWithSharedErrorMessage() throws Exception {
        when(invitationService.rejectInvitation(91L, 7L))
                .thenThrow(new BusinessException(ErrorCode.INV_TRIP_DELETED));

        mockMvc.perform(post("/api/v1/invitations/{invitationId}/reject", 91)
                        .header(HttpHeaders.AUTHORIZATION, authorization()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INV_TRIP_DELETED"))
                .andExpect(jsonPath("$.message").value("삭제된 여행방의 초대에는 응답할 수 없습니다."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"accept", "reject"})
    void respondingToInvitationRequiresAuthentication(String action) throws Exception {
        mockMvc.perform(post("/api/v1/invitations/{invitationId}/{action}", 91, action))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        verifyNoInteractions(invitationService);
    }

    private String authorization() {
        return "Bearer " + jwtTokenProvider.createAccessToken(7L, "inviter@example.com", UserRole.USER);
    }
}
