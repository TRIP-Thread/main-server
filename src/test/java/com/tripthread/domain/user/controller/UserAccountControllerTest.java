package com.tripthread.domain.user.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.tripthread.domain.auth.service.AuthService;
import com.tripthread.domain.feed.service.PostWithdrawalService;
import com.tripthread.domain.trip.service.TripService;
import com.tripthread.domain.user.dto.UserAuthAccount;
import com.tripthread.domain.user.enums.UserRole;
import com.tripthread.domain.user.mapper.UserMapper;
import com.tripthread.domain.user.service.UserAccountServiceImpl;
import com.tripthread.global.config.CorsProperties;
import com.tripthread.global.config.SecurityConfig;
import com.tripthread.global.config.StorageProperties;
import com.tripthread.global.security.CustomAccessDeniedHandler;
import com.tripthread.global.security.CustomAuthenticationEntryPoint;
import com.tripthread.global.security.JwtAuthenticationFilter;
import com.tripthread.global.security.JwtProperties;
import com.tripthread.global.security.JwtTokenProvider;
import com.tripthread.global.storage.LocalFileStorageService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

@WebMvcTest(controllers = UserAccountController.class, properties = {
        "app.jwt.cookie-secure=true", "app.jwt.cookie-same-site=None"
})
@Import({
        UserAccountServiceImpl.class, LocalFileStorageService.class, SecurityConfig.class,
        JwtTokenProvider.class, JwtAuthenticationFilter.class,
        CustomAuthenticationEntryPoint.class, CustomAccessDeniedHandler.class
})
@EnableConfigurationProperties({JwtProperties.class, CorsProperties.class, StorageProperties.class})
@ActiveProfiles("test")
class UserAccountControllerTest {

    private static final String ME = "/api/v1/users/me";
    private static final String IMAGE = ME + "/profile-image";
    private static final String NICKNAME = ME + "/nickname";
    private static final String WITHDRAW = ME + "/withdraw";

    @TempDir static Path uploads;

    @DynamicPropertySource
    static void storageProperties(DynamicPropertyRegistry registry) {
        registry.add("app.storage.upload-dir", () -> uploads.toString());
    }

    @Autowired private MockMvc mvc;
    @Autowired private JwtTokenProvider tokens;
    @Autowired private PasswordEncoder encoder;

    @MockitoBean private UserMapper users;
    @MockitoBean private AuthService auth;
    @MockitoBean private PostWithdrawalService posts;
    @MockitoBean private TripService trips;
    @MockitoBean private PlatformTransactionManager transactions;

    private String bearer;

    @BeforeEach
    void authenticate() {
        bearer = "Bearer " + tokens.createAccessToken(7L, "me@example.test", UserRole.USER);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    }

    @Test
    void requiresAuthenticationForEveryWrite() throws Exception {
        mvc.perform(patch(NICKNAME)).andExpect(status().isUnauthorized());
        mvc.perform(multipart(HttpMethod.PATCH, IMAGE)).andExpect(status().isUnauthorized());
        mvc.perform(delete(IMAGE)).andExpect(status().isUnauthorized());
        mvc.perform(post(WITHDRAW)).andExpect(status().isUnauthorized());
        verifyNoInteractions(users, auth, posts, trips);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"nickname\":null}", "{\"nickname\":\"\"}", "{\"nickname\":\"　 \"}",
            "{\"nickname\":\"123456789012345678901234567890123456789012345678901\"}"})
    void rejectsMissingBlankOrTooLongNickname(String json) throws Exception {
        mvc.perform(patch(NICKNAME).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"))
                .andExpect(jsonPath("$.errors[0].field").value("nickname"));
        verifyNoInteractions(users);
    }

    @Test
    void updatesOnlyPrincipalAndKeepsWhitespaceAtLengthLimit() throws Exception {
        activeAccount("unused");
        String nickname = " " + "제주".repeat(24) + " ";
        when(users.updateNickname(7, nickname)).thenReturn(1);
        mvc.perform(patch(NICKNAME).header(HttpHeaders.AUTHORIZATION, bearer).param("userId", "9")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"" + nickname + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(7))
                .andExpect(jsonPath("$.data.nickname").value(nickname));
    }

    @Test
    void returnsConflictOnReservedNickname() throws Exception {
        activeAccount("unused");
        when(users.existsOtherByNicknameIncludingWithdrawn(7, "탈퇴회원")).thenReturn(true);
        mvc.perform(patch(NICKNAME).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"nickname\":\"탈퇴회원\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("USER_NICKNAME_ALREADY_EXISTS"));
    }

    @ParameterizedTest
    @CsvSource({"a.jpg,image/jpeg,0,FILE_EMPTY", "a.gif,image/png,1,FILE_INVALID_TYPE",
            "a.png,text/plain,1,FILE_INVALID_TYPE", "a.webp,image/webp,5242881,FILE_SIZE_EXCEEDED"})
    void validatesImageThroughLocalStorage(String name, String mime, int size, String code) throws Exception {
        activeAccount("unused");
        mvc.perform(multipart(HttpMethod.PATCH, IMAGE)
                        .file(new MockMultipartFile("image", name, mime, new byte[size]))
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(code));
        verify(users, never()).findAuthAccountByIdForUpdate(7);
    }

    @Test
    void uploadsOneImageForPrincipalAndReturnsTheStoredUrl() throws Exception {
        activeAccount("unused");
        when(users.updateProfileImage(eq(7L), anyString())).thenReturn(1);
        var file = new MockMultipartFile("image", "photo.png", "image/png", new byte[]{1, 2, 3});

        var response = mvc.perform(multipart(HttpMethod.PATCH, IMAGE).file(file)
                        .header(HttpHeaders.AUTHORIZATION, bearer).param("userId", "9"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.userId").value(7))
                .andExpect(jsonPath("$.data.profileImageUrl").isString())
                .andReturn().getResponse();

        String url = JsonPath.read(response.getContentAsString(), "$.data.profileImageUrl");
        assertThat(url).startsWith("/uploads/profiles/").endsWith(".png");
        verify(users).updateProfileImage(7, url);
        assertThat(uploads.resolve(url.substring("/uploads/".length()))).hasBinaryContent(file.getBytes());
    }

    @Test
    void rejectsAccountWithdrawnDuringUploadAndRemovesTheNewFile() throws Exception {
        activeAccount("unused");
        when(users.findAuthAccountByIdForUpdate(7)).thenReturn(Optional.of(
                new UserAuthAccount(7, "me@example.test", "unused", "나", "/old", UserRole.USER, true)));
        var file = new MockMultipartFile("image", "avatar.webp", "image/webp", new byte[]{1});
        mvc.perform(multipart(HttpMethod.PATCH, IMAGE).file(file).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
        verify(users, never()).updateProfileImage(eq(7L), anyString());
        try (var paths = Files.walk(uploads)) {
            assertThat(paths.noneMatch(path -> path.toString().endsWith(".webp"))).isTrue();
        }
    }

    @Test
    void requiresExactlyOneImageFile() throws Exception {
        mvc.perform(multipart(HttpMethod.PATCH, IMAGE).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isBadRequest());
        for (String extra : new String[]{"image", "extra"}) {
            mvc.perform(multipart(HttpMethod.PATCH, IMAGE).file("image", new byte[]{1}).file(extra, new byte[]{2})
                            .header(HttpHeaders.AUTHORIZATION, bearer))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"));
        }
        verifyNoInteractions(users);
    }

    @Test
    void deletesOnlyTheReferenceAndReturnsExplicitNull() throws Exception {
        activeAccount("unused");
        when(users.updateProfileImage(7, null)).thenReturn(1);
        mvc.perform(delete(IMAGE).header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(7))
                .andExpect(jsonPath("$.data.profileImageUrl").value(nullValue()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"currentPassword\":\"\"}", "{\"currentPassword\":null}"})
    void requiresCurrentPassword(String body) throws Exception {
        mvc.perform(post(WITHDRAW).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_INPUT"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        verifyNoInteractions(users, auth, posts, trips);
    }

    @Test
    void invalidPasswordDoesNotClearCookieOrRevokeSessions() throws Exception {
        activeAccount(encoder.encode("correct password"));
        mvc.perform(post(WITHDRAW).header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"currentPassword\":\"wrong\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("USER_INVALID_CURRENT_PASSWORD"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        verify(users, never()).findAuthAccountByIdForUpdate(7);
        verifyNoInteractions(auth, posts, trips, transactions);
    }

    @Test
    void withdrawsPrincipalWithoutRequiringAuthPathCookieAndExpiresItWithConfiguredAttributes() throws Exception {
        activeAccount(encoder.encode("current password"));
        when(users.softDelete(7)).thenReturn(1);
        mvc.perform(post(WITHDRAW).header(HttpHeaders.AUTHORIZATION, bearer).param("userId", "8")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"currentPassword\":\"current password\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").value(nullValue()))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
                        containsString("refreshToken=;"), containsString("Path=/api/v1/auth;"),
                        containsString("HttpOnly"), containsString("Secure"),
                        containsString("SameSite=None"), containsString("Max-Age=0"))));
        verify(auth).revokeAllRefreshTokens(7);
        verify(posts).deletePostsOnWithdraw(7);
        verify(trips).leaveAllTripsOnWithdraw(7L);
    }

    private void activeAccount(String hash) {
        var account = Optional.of(new UserAuthAccount(7, "me@example.test", hash, "나", "/old", UserRole.USER, false));
        when(users.findAuthAccountById(7)).thenReturn(account);
        when(users.findAuthAccountByIdForUpdate(7)).thenReturn(account);
    }
}
