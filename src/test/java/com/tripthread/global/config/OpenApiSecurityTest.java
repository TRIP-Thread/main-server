package com.tripthread.global.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tripthread.domain.auth.mapper.EmailVerificationCodeMapper;
import com.tripthread.domain.user.mapper.UserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OpenApiSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserMapper userMapper;

    @MockitoBean
    private EmailVerificationCodeMapper emailVerificationCodeMapper;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void publicHealthOperationOverridesDefaultBearerSecurity() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.security[0].bearerAuth").isArray())
                .andExpect(jsonPath("$.paths['/api/v1/health'].get.security").isArray())
                .andExpect(jsonPath("$.paths['/api/v1/health'].get.security").isEmpty());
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
}
