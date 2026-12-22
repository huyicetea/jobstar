package com.jobstar.auth.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobstar.auth.model.dto.request.RegisterRequest;
import com.jobstar.auth.model.dto.response.AuthResponse;
import com.jobstar.auth.model.dto.response.UserResponse;
import com.jobstar.auth.model.enums.Role;
import com.jobstar.auth.model.enums.UserStatus;
import com.jobstar.auth.service.AuthService;
import com.jobstar.common.error.ApiException;
import com.jobstar.common.error.ErrorCode;
import com.jobstar.common.error.GlobalExceptionHandler;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@ExtendWith(MockitoExtension.class)
class AuthControllerTest {

    @Mock
    private AuthService authService;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new AuthController(authService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private UserResponse user(Role role, UserStatus status) {
        return new UserResponse(UUID.randomUUID(), "jane@example.com", "Jane", role, status, null);
    }

    @Test
    void registerReturns201WithUserAndNoPassword() throws Exception {
        when(authService.register(any(RegisterRequest.class))).thenReturn(user(Role.USER, UserStatus.ACTIVE));

        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"jane@example.com\",\"password\":\"correct-horse\",\"fullName\":\"Jane\",\"role\":\"USER\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("jane@example.com"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void registerWithInvalidFieldsReturns400WithDetails() throws Exception {
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\",\"password\":\"short\",\"fullName\":\"\",\"role\":\"USER\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details.length()").value(3));
        verify(authService, never()).register(any());
    }

    @Test
    void registerWithMissingRoleReturns400() throws Exception {
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"jane@example.com\",\"password\":\"correct-horse\",\"fullName\":\"Jane\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void registerWithInvalidNestedCompanyReturns400() throws Exception {
        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"hr@acme.com\",\"password\":\"correct-horse\",\"fullName\":\"Hana\",\"role\":\"HR\",\"company\":{\"name\":\"\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void duplicateEmailMapsToConflict() throws Exception {
        when(authService.register(any(RegisterRequest.class)))
                .thenThrow(new ApiException(ErrorCode.CONFLICT, "Email or company tax code is already registered"));

        mvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"jane@example.com\",\"password\":\"correct-horse\",\"fullName\":\"Jane\",\"role\":\"USER\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONFLICT"));
    }

    @Test
    void loginReturnsTokensAndUser() throws Exception {
        when(authService.login(any())).thenReturn(new AuthResponse("access", "refresh", user(Role.USER, UserStatus.ACTIVE)));

        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"jane@example.com\",\"password\":\"correct-horse\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access"))
                .andExpect(jsonPath("$.refreshToken").value("refresh"))
                .andExpect(jsonPath("$.user.role").value("USER"));
    }

    @Test
    void badCredentialsMapTo401() throws Exception {
        when(authService.login(any())).thenThrow(new ApiException(ErrorCode.UNAUTHORIZED, "Invalid email or password"));

        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"jane@example.com\",\"password\":\"wrong-password\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void pendingAccountMapsTo403() throws Exception {
        when(authService.login(any())).thenThrow(new ApiException(ErrorCode.FORBIDDEN, "Account is pending approval"));

        mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"hr@acme.com\",\"password\":\"correct-horse\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void refreshWithBlankTokenReturns400() throws Exception {
        mvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void refreshReturnsNewTokens() throws Exception {
        when(authService.refresh(any())).thenReturn(new AuthResponse("access2", "refresh2", user(Role.USER, UserStatus.ACTIVE)));

        mvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"old\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").value("refresh2"));
    }
}
