package com.tripthread.global.config;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.ai.mapper.AiGenerationMapper;
import com.tripthread.domain.ai.mapper.AiItineraryMapper;
import com.tripthread.domain.auth.mapper.EmailVerificationCodeMapper;
import com.tripthread.domain.auth.mapper.RefreshTokenMapper;
import com.tripthread.domain.chat.mapper.ChatMapper;
import com.tripthread.domain.chat.mapper.ChatSharingMapper;
import com.tripthread.domain.feed.mapper.FeedCommandMapper;
import com.tripthread.domain.feed.mapper.FeedMapper;
import com.tripthread.domain.feed.mapper.PostWithdrawalMapper;
import com.tripthread.domain.invitation.mapper.InvitationMapper;
import com.tripthread.domain.notice.mapper.NoticeMapper;
import com.tripthread.domain.place.mapper.PlaceMapper;
import com.tripthread.domain.place.mapper.PlaceSeedMapper;
import com.tripthread.domain.plan.mapper.PlanPlaceMapper;
import com.tripthread.domain.plan.mapper.PlanRegistrationMapper;
import com.tripthread.domain.plan.mapper.PlanScheduleMapper;
import com.tripthread.domain.trip.mapper.TripChatMapper;
import com.tripthread.domain.trip.mapper.TripListMapper;
import com.tripthread.domain.trip.mapper.TripMapper;
import com.tripthread.domain.trip.mapper.TripMemberMapper;
import com.tripthread.domain.user.mapper.UserMapper;
import com.tripthread.domain.user.mapper.UserQueryMapper;
import com.tripthread.domain.user.mapper.UserSummaryMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@MockitoBean(types = {
        EmailVerificationCodeMapper.class, RefreshTokenMapper.class, InvitationMapper.class, NoticeMapper.class,
        PlaceMapper.class, PlanPlaceMapper.class, PlaceSeedMapper.class,
        TripListMapper.class, TripMapper.class, TripMemberMapper.class,
        UserMapper.class, UserQueryMapper.class, UserSummaryMapper.class,
        JavaMailSender.class, PlatformTransactionManager.class, AiGenerationMapper.class,
        ChatMapper.class, TripChatMapper.class, ChatSharingMapper.class, PlanRegistrationMapper.class,
        PostWithdrawalMapper.class, FeedMapper.class, FeedCommandMapper.class
})
class OpenApiSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PlanScheduleMapper planScheduleMapper;

    @MockitoBean
    private AiItineraryMapper aiItineraryMapper;

    @Test
    void publishesAiItineraryOperationsWithInheritedBearerSecurity() throws Exception {
        String path = "/api/v1/trips/{tripId}/ai-itineraries";
        String detail = path + "/{aiItineraryId}";
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['" + path + "'].get.summary").value("저장된 AI 일정 목록 조회"))
                .andExpect(jsonPath("$.paths['" + path + "/generate'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['" + path + "/generate'].post.security").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['" + detail + "/regenerate'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['" + detail + "/regenerate'].post.security").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.components.schemas.GenerateAiItineraryRequest.properties.userPrompt.type")
                        .value("string"))
                .andExpect(jsonPath("$.components.schemas.RegenerateAiItineraryRequest.properties.userPrompt.type")
                        .value("string"))
                .andExpect(jsonPath("$.paths['" + detail + "'].get.summary").value("AI 추천 일정 상세 조회"))
                .andExpect(jsonPath("$.paths['" + detail + "'].delete.summary").value("저장된 AI 일정 삭제"))
                .andExpect(jsonPath("$.paths['" + detail + "/save'].post.summary").value("AI 추천 일정 저장"))
                .andExpect(jsonPath("$.paths['" + detail + "/save'].post.security").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.components.schemas.SaveAiItineraryRequest.properties.title.type").value("string"));
    }

    @Test
    void publishesFeedCommandsWithJsonAndImageParts() throws Exception {
        String multipart = "$.paths['/api/v1/posts'].post.requestBody.content['multipart/form-data']";
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/posts'].post.responses['201']").exists())
                .andExpect(jsonPath(multipart + ".schema.required").value(containsInAnyOrder("request", "images")))
                .andExpect(jsonPath(multipart + ".encoding.request.contentType").value("application/json"))
                .andExpect(jsonPath(multipart + ".schema.properties.images.items.format").value("binary"))
                .andExpect(jsonPath(multipart + ".schema.properties.images.minItems").value(1))
                .andExpect(jsonPath(multipart + ".schema.properties.images.maxItems").value(5))
                .andExpect(jsonPath(multipart + ".schema.properties.request['$ref']")
                        .value("#/components/schemas/CreatePostRequest"))
                .andExpect(jsonPath("$.components.schemas.CreatePostRequest.required")
                        .value(containsInAnyOrder("content", "placeMode", "placeIds")))
                .andExpect(jsonPath("$.components.schemas.CreatePostRequest.properties.course['$ref']")
                        .value("#/components/schemas/PostCourseRequest"))
                .andExpect(jsonPath("$.components.schemas.PostCourseRequest.properties.days.items['$ref']")
                        .value("#/components/schemas/CourseDayRequest"))
                .andExpect(jsonPath("$.components.schemas.CourseDayRequest.properties.placeIds.items.type")
                        .value("integer"))
                .andExpect(jsonPath("$.components.schemas.PostDetailResponse.properties.course['$ref']")
                        .value("#/components/schemas/PostCourseResponse"))
                .andExpect(jsonPath("$.components.schemas.PostSummaryResponse.properties.courseSummary['$ref']")
                        .value("#/components/schemas/CourseSummary"))
                .andExpect(jsonPath("$.components.schemas.UpdatePostRequest.properties.content.type").value("string"))
                .andExpect(jsonPath("$.paths['/api/v1/posts'].post.security").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/v1/posts/{postId}'].patch.security").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/v1/posts/{postId}'].delete.security").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/v1/posts/{postId}/like'].post.security").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/v1/posts/{postId}/like'].delete.security").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/v1/posts/{postId}'].delete.requestBody").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/posts/{postId}/like'].post.requestBody").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/posts/{postId}/like'].delete.requestBody").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/posts/{postId}'].patch.summary").value("게시물 본문 수정"))
                .andExpect(jsonPath("$.paths['/api/v1/posts/{postId}'].delete.summary").value("게시물 논리 삭제"))
                .andExpect(jsonPath("$.paths['/api/v1/posts/{postId}/like'].post.summary").value("게시물 좋아요 등록"))
                .andExpect(jsonPath("$.paths['/api/v1/posts/{postId}/like'].delete.summary").value("게시물 좋아요 취소"));
    }

    @Test
    void publishesAuthenticatedFeedReads() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/posts'].get.summary").value("홈 피드 목록 조회"))
                .andExpect(jsonPath("$.paths['/api/v1/posts'].get.security").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/v1/posts/{postId}'].get.summary").value("게시물 상세 조회"))
                .andExpect(jsonPath("$.paths['/api/v1/posts/{postId}'].get.security").doesNotHaveJsonPath());
    }

    @Test
    void publishesChatOperationsWithInheritedBearerSecurityAndNoReadRequestBody() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/messages'].get.summary")
                        .value("채팅 내역 조회"))
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/messages'].get.security").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/messages/read'].post.summary")
                        .value("채팅 읽음 처리"))
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/messages/read'].post.requestBody").doesNotExist());
    }

    @Test
    void publishesChatSharingOperationsAndHidesValidationHelper() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/messages/share'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/shared-places'].get.summary")
                        .value("공유 장소 모아보기"))
                .andExpect(jsonPath("$.components.schemas.ShareMessageRequest.properties.type").exists())
                .andExpect(jsonPath("$.components.schemas.ShareMessageRequest.properties.targetValid").doesNotExist());
    }

    @Test
    void publishesProfileWritesWithSingleImagePartAndInheritedBearerSecurity() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/users/me/nickname'].patch.summary").value("본인 닉네임 수정"))
                .andExpect(jsonPath("$.paths['/api/v1/users/me/profile-image'].patch.requestBody.content"
                        + "['multipart/form-data'].schema.properties.image.format").value("binary"))
                .andExpect(jsonPath("$.paths['/api/v1/users/me/profile-image'].delete.summary").value("본인 프로필 사진 삭제"))
                .andExpect(jsonPath("$.paths['/api/v1/users/me/withdraw'].post.summary").value("회원 탈퇴"))
                .andExpect(jsonPath("$.paths['/api/v1/users/me/withdraw'].post.security").doesNotHaveJsonPath());
    }

    @Test
    void publishesPlanOperations() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/plan'].get.summary").value("공동 일정 조회"))
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/plan/places'].post.summary")
                        .value("공동 일정 장소 추가"))
                .andExpect(jsonPath("$.components.schemas.AddPlanPlaceRequest.properties.expectedVersion.type")
                        .value("integer"));
    }

    @Test
    void publishesAiApplicationWithRequiredVersionAndFullPlanResponse() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/plan/apply-ai'].post.summary")
                        .value("AI 추천 일정 적용"))
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/plan/apply-ai'].post.responses['200']").exists())
                .andExpect(jsonPath("$.components.schemas.ApplyAiItineraryRequest.required",
                        containsInAnyOrder("aiItineraryId", "expectedVersion")))
                .andExpect(jsonPath("$.components.schemas.ApplyAiItineraryRequest.properties.aiItineraryId.type")
                        .value("integer"));
    }

    @Test
    void publishesPublicNoticeReadsAndProtectedWrites() throws Exception {
        String list = "$.paths['/api/v1/notices']";
        String detail = "$.paths['/api/v1/notices/{noticeId}']";
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath(list + ".get.security").isArray())
                .andExpect(jsonPath(list + ".get.security").isEmpty())
                .andExpect(jsonPath(detail + ".get.security").isArray())
                .andExpect(jsonPath(detail + ".get.security").isEmpty())
                .andExpect(jsonPath(list + ".post.responses['201']").exists())
                .andExpect(jsonPath(list + ".post.security").doesNotHaveJsonPath())
                .andExpect(jsonPath(detail + ".patch.responses['200']").exists())
                .andExpect(jsonPath(detail + ".patch.security").doesNotHaveJsonPath())
                .andExpect(jsonPath(detail + ".delete.responses['200']").exists())
                .andExpect(jsonPath(detail + ".delete.security").doesNotHaveJsonPath());
    }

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
                .andExpect(jsonPath("$.components.schemas.UpdateTripPeriodRequest.properties.startDate.format")
                        .value("date"))
                .andExpect(jsonPath("$.components.schemas.UpdateTripPeriodRequest.properties.expectedVersion.type")
                        .value("integer"))
                .andExpect(jsonPath("$.components.schemas.CreateInvitationRequest.properties.inviteeUserId.type")
                        .value("integer"));
    }

    @Test
    void endpointsPublishTitlesAndTags() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("TRIP Thread 백엔드 API"))
                .andExpect(jsonPath("$.paths['/api/v1/trips'].get.summary").value("여행방 목록 조회"))
                .andExpect(jsonPath("$.paths['/api/v1/trips'].get.parameters[*].name")
                        .value(containsInAnyOrder("page", "size", "placeId")))
                .andExpect(jsonPath("$.paths['/api/v1/trips'].get.requestBody").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.paths['/api/v1/trips'].post.summary").value("여행방 생성"))
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/period'].patch.summary").value("여행 기간 변경"))
                .andExpect(jsonPath("$.paths['/api/v1/trips'].post.tags[0]").value("여행방"))
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/members/me'].delete.summary").value("여행방 나가기"))
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/members/me'].delete.requestBody").doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/invitations'].post.summary").value("여행방 초대 발송"))
                .andExpect(jsonPath("$.paths['/api/v1/trips/{tripId}/invitations'].post.tags[0]").value("초대"))
                .andExpect(jsonPath("$.paths['/api/v1/invitations/received'].get.summary").value("받은 초대 조회"))
                .andExpect(jsonPath("$.paths['/api/v1/invitations/sent'].get.summary").value("보낸 초대 조회"))
                .andExpect(jsonPath("$.paths['/api/v1/invitations/{invitationId}/accept'].post.summary")
                        .value("여행방 초대 수락"))
                .andExpect(jsonPath("$.paths['/api/v1/invitations/{invitationId}/accept'].post.requestBody")
                        .doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/invitations/{invitationId}/reject'].post.summary")
                        .value("여행방 초대 거절"))
                .andExpect(jsonPath("$.paths['/api/v1/invitations/{invitationId}/reject'].post.requestBody")
                        .doesNotExist())
                .andExpect(jsonPath("$.paths['/api/v1/health'].get.summary").value("백엔드 서버 응답 확인"))
                .andExpect(jsonPath("$.paths['/api/v1/health'].get.tags[0]").value("서버 상태"));
    }

    @Test
    void publicAuthChecksOverrideDefaultBearerSecurity() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/auth/check-email'].get.security").isArray())
                .andExpect(jsonPath("$.paths['/api/v1/auth/check-email'].get.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/auth/check-email'].get.parameters[0].name").value("email"))
                .andExpect(jsonPath("$.paths['/api/v1/auth/check-nickname'].get.security").isArray())
                .andExpect(jsonPath("$.paths['/api/v1/auth/check-nickname'].get.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/auth/check-nickname'].get.parameters[0].name").value("nickname"));
    }

    @Test
    void publicEmailVerificationOperationsOverrideDefaultBearerSecurity() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/auth/email-verifications'].post.security").isArray())
                .andExpect(jsonPath("$.paths['/api/v1/auth/email-verifications'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/auth/email-verifications/verify'].post.security").isArray())
                .andExpect(jsonPath("$.paths['/api/v1/auth/email-verifications/verify'].post.security").isEmpty());
    }

    @Test
    void authOperationsPublishThePublicEndpointsAndInheritBearerForLogout() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/v1/auth/signup'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/auth/reissue'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/auth/password-reset'].post.security").isEmpty())
                .andExpect(jsonPath("$.paths['/api/v1/auth/logout'].post.security").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.components.schemas.SignupRequest.properties.verificationToken.type").value("string"))
                .andExpect(jsonPath("$.components.schemas.PasswordResetRequest.properties.verificationToken.type").value("string"));
    }
}
