package com.tripthread.domain.chat.controller;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.chat.dto.response.ReadMessagesResponse;
import com.tripthread.domain.chat.service.ChatService;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.global.config.CorsProperties;
import com.tripthread.global.config.SecurityConfig;
import com.tripthread.global.response.CursorResponse;
import com.tripthread.global.security.CustomAccessDeniedHandler;
import com.tripthread.global.security.CustomAuthenticationEntryPoint;
import com.tripthread.global.security.JwtAuthenticationFilter;
import com.tripthread.global.security.JwtProperties;
import com.tripthread.global.security.JwtTokenProvider;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ChatController.class)
@Import({SecurityConfig.class, JwtTokenProvider.class, JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
@ActiveProfiles("test")
class ChatControllerTest {
    @Autowired private MockMvc mvc;
    @Autowired private JwtTokenProvider tokens;
    @MockitoBean private ChatService service;

    @Test
    void usesDefaultsAndReturnsCursorEnvelope() throws Exception {
        when(service.getMessages(33L, 7L, null, 30)).thenReturn(CursorResponse.of(List.of(), null, false));
        mvc.perform(get("/api/v1/trips/33/messages").header(HttpHeaders.AUTHORIZATION, auth()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items").isEmpty())
                .andExpect(jsonPath("$.data.hasNext").value(false));
    }

    @Test
    void marksReadWithoutRequestBody() throws Exception {
        when(service.markRead(33L, 7L)).thenReturn(new ReadMessagesResponse(33L, 123L));
        mvc.perform(post("/api/v1/trips/33/messages/read").header(HttpHeaders.AUTHORIZATION, auth()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.lastReadMessageId").value(123));
    }

    @Test
    void requiresAuthenticationForBothEndpoints() throws Exception {
        mvc.perform(get("/api/v1/trips/33/messages")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/trips/33/messages/read")).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }

    @Test
    void rejectsMalformedQueryBeforeService() throws Exception {
        mvc.perform(get("/api/v1/trips/33/messages").param("beforeMessageId", "wrong")
                        .header(HttpHeaders.AUTHORIZATION, auth()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(service);
    }

    private String auth() {
        return "Bearer " + tokens.createAccessToken(7L, "chat@example.test", UserRole.USER);
    }
}
