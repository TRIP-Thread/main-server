package com.tripthread.global.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.invitation.mapper.InvitationMapper;
import com.tripthread.domain.trip.mapper.TripMapper;
import com.tripthread.domain.trip.mapper.TripMemberMapper;
import com.tripthread.domain.user.mapper.UserSummaryMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@MockitoBean(types = {TripMapper.class, TripMemberMapper.class, InvitationMapper.class, UserSummaryMapper.class})
class OpenApiSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void publicHealthOperationOverridesDefaultBearerSecurity() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/v1/health'].get.security").isArray())
                .andExpect(jsonPath("$.paths['/api/v1/health'].get.security").isEmpty());
    }

    @Test
    void createEndpointsPublishTypedRequestSchemas() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.CreateTripRequest.properties.title.type").value("string"))
                .andExpect(jsonPath("$.components.schemas.CreateTripRequest.properties.startDate.format").value("date"))
                .andExpect(jsonPath("$.components.schemas.CreateInvitationRequest.properties.inviteeUserId.type")
                        .value("integer"));
    }
}
