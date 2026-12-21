package com.tripthread.domain.notice.controller;

import static org.hamcrest.Matchers.aMapWithSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.notice.dto.request.NoticeWriteRequest;
import com.tripthread.domain.notice.dto.response.NoticeDetailResponse;
import com.tripthread.domain.notice.dto.response.NoticeListItem;
import com.tripthread.domain.notice.service.NoticeService;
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
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(NoticeController.class)
@Import({
        SecurityConfig.class, JwtTokenProvider.class, JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class
})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class})
@ActiveProfiles("test")
class NoticeControllerTest {

    private static final String NOTICES = "/api/v1/notices";
    private static final String DETAIL = NOTICES + "/12";
    private static final String BODY = """
            {"title":"점검","content":"안내"}
            """;
    private static final long ADMIN_ID = 7L;
    private static final OffsetDateTime TIME = OffsetDateTime.parse("2026-12-11T09:00:00+09:00");
    private static final NoticeDetailResponse NOTICE =
            new NoticeDetailResponse(12, "점검", "안내", ADMIN_ID, "관리자", TIME, TIME);

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtTokenProvider tokens;
    @Autowired private JwtProperties jwtProperties;
    @MockitoBean private NoticeService service;

    @Test
    void anonymousReadsExposeOnlyTheSpecifiedFields() throws Exception {
        var item = new NoticeListItem(12, "점검", "관리자", TIME, TIME);
        when(service.findNotices(0, 20)).thenReturn(PageResponse.of(List.of(item), 0, 20, 21));
        when(service.getNotice(12)).thenReturn(NOTICE);

        mockMvc.perform(get(NOTICES))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(21))
                .andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.hasNext").value(true))
                .andExpect(jsonPath("$.data.items[0]", aMapWithSize(5)))
                .andExpect(jsonPath("$.data.items[0].noticeId").value(12))
                .andExpect(jsonPath("$.data.items[0].title").value("점검"))
                .andExpect(jsonPath("$.data.items[0].authorNickname").value("관리자"))
                .andExpect(jsonPath("$.data.items[0].createdAt").value("2026-12-11T09:00:00+09:00"))
                .andExpect(jsonPath("$.data.items[0].updatedAt").value("2026-12-11T09:00:00+09:00"));
        mockMvc.perform(get(DETAIL))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", aMapWithSize(7)))
                .andExpect(jsonPath("$.data.content").value("안내"))
                .andExpect(jsonPath("$.data.authorId").value(ADMIN_ID));
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void bothRolesCanRead(UserRole role) throws Exception {
        when(service.findNotices(1, 50)).thenReturn(PageResponse.of(List.of(), 1, 50, 0));
        when(service.getNotice(12)).thenReturn(NOTICE);
        mockMvc.perform(get(NOTICES + "?page=1&size=50").header(HttpHeaders.AUTHORIZATION, bearer(role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.size").value(50));
        mockMvc.perform(get(DETAIL).header(HttpHeaders.AUTHORIZATION, bearer(role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.noticeId").value(12));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=text", "size=1.5", "page=2147483648"})
    void rejectsMalformedPaging(String query) throws Exception {
        mockMvc.perform(get(NOTICES + "?" + query))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        verifyNoInteractions(service);
    }

    @Test
    void deniesAllWritesBeforeCallingService() throws Exception {
        for (var request : List.of(post(NOTICES), patch(DETAIL), delete(DETAIL))) {
            mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
            mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(UserRole.USER)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        }
        verifyNoInteractions(service);
    }

    @Test
    void expiredAndInvalidTokensAllowPublicReadsButDenyWrites() throws Exception {
        var expiredProvider = new JwtTokenProvider(new JwtProperties(jwtProperties.secret(), -10, 3600, false, "Lax"));
        String expired = expiredProvider.createAccessToken(ADMIN_ID, "admin@example.test", UserRole.ADMIN);
        when(service.findNotices(0, 20)).thenReturn(PageResponse.of(List.of(), 0, 20, 0));
        when(service.getNotice(12)).thenReturn(NOTICE);
        checkRejectedToken(expired, "AUTH_TOKEN_EXPIRED");
        checkRejectedToken("invalid-token", "AUTH_TOKEN_INVALID");
    }

    private void checkRejectedToken(String token, String code) throws Exception {
        for (var path : List.of(NOTICES, DETAIL)) {
            mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andExpect(status().isOk());
        }
        for (var request : List.of(post(NOTICES), patch(DETAIL), delete(DETAIL))) {
            mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content(BODY))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value(code));
        }
    }

    @Test
    void rejectsNonNumericIdsAndMalformedJson() throws Exception {
        String invalidPath = NOTICES + "/abc";
        for (var request : List.of(get(invalidPath), admin(patch(invalidPath)).content(BODY),
                admin(delete(invalidPath)), admin(post(NOTICES)).content("{"), admin(patch(DETAIL)).content("{"))) {
            mockMvc.perform(request)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("COMMON_BAD_REQUEST"));
        }
        verifyNoInteractions(service);
    }

    @Test
    void writesAsAuthenticatedAdminAndIgnoresClientAuthorId() throws Exception {
        String title = "📢".repeat(200);
        when(service.createNotice(ADMIN_ID, new NoticeWriteRequest(title, "안내")))
                .thenReturn(new NoticeDetailResponse(12, title, "안내", ADMIN_ID, "관리자", TIME, TIME));
        when(service.updateNotice(ADMIN_ID, 12, new NoticeWriteRequest("점검", "안내"))).thenReturn(NOTICE);

        mockMvc.perform(admin(post(NOTICES)).content("""
                        {"title":"%s","content":"안내","authorId":999}
                        """.formatted(title)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.authorId").value(ADMIN_ID))
                .andExpect(jsonPath("$.data.title").value(title));
        mockMvc.perform(admin(patch(DETAIL)).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.title").value("점검"))
                .andExpect(jsonPath("$.data.content").value("안내"));
        mockMvc.perform(admin(delete(DETAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").value(nullValue()));
        verify(service).deleteNotice(ADMIN_ID, 12);
    }

    @Test
    void bothWriteBodiesRequireTitleAndContentAndLimitTitleTo200Characters() throws Exception {
        for (var request : List.of(post(NOTICES), patch(DETAIL))) {
            admin(request);
            for (String invalid : List.of("{}", "{\"title\":\" \",\"content\":\"  \"}")) {
                mockMvc.perform(request.content(invalid))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"))
                        .andExpect(jsonPath("$.errors.length()").value(2));
            }
            mockMvc.perform(request.content("""
                            {"title":"%s","content":"안내"}
                            """.formatted("가".repeat(201))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"))
                    .andExpect(jsonPath("$.errors[0].field").value("title"));
        }
        verifyNoInteractions(service);
    }

    @Test
    void mapsMissingNoticesTo404ForReadsUpdatesAndDeletes() throws Exception {
        var missing = new BusinessException(ErrorCode.NOTICE_NOT_FOUND);
        when(service.getNotice(12)).thenThrow(missing);
        when(service.updateNotice(ADMIN_ID, 12, new NoticeWriteRequest("점검", "안내"))).thenThrow(missing);
        doThrow(missing).when(service).deleteNotice(ADMIN_ID, 12);
        for (var request : List.of(get(DETAIL), admin(patch(DETAIL)).content(BODY), admin(delete(DETAIL)))) {
            mockMvc.perform(request)
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOTICE_NOT_FOUND"));
        }
    }

    private MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, bearer(UserRole.ADMIN))
                .contentType(MediaType.APPLICATION_JSON);
    }

    private String bearer(UserRole role) {
        return "Bearer " + tokens.createAccessToken(ADMIN_ID, "viewer@example.test", role);
    }
}
