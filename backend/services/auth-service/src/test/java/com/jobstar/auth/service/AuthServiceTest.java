package com.jobstar.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.jobstar.auth.model.dto.request.CompanyRequest;
import com.jobstar.auth.model.dto.request.LoginRequest;
import com.jobstar.auth.model.dto.request.RefreshRequest;
import com.jobstar.auth.model.dto.request.RegisterRequest;
import com.jobstar.auth.model.dto.response.AuthResponse;
import com.jobstar.auth.model.dto.response.UserResponse;
import com.jobstar.auth.model.entity.AuthOutboxEvent;
import com.jobstar.auth.model.entity.Company;
import com.jobstar.auth.model.entity.User;
import com.jobstar.auth.model.enums.Role;
import com.jobstar.auth.model.enums.UserStatus;
import com.jobstar.auth.repository.AuthOutboxRepository;
import com.jobstar.auth.repository.CompanyRepository;
import com.jobstar.auth.repository.UserRepository;
import com.jobstar.auth.security.JwtKeyProvider;
import com.jobstar.auth.security.JwtService;
import com.jobstar.common.error.ApiException;
import com.jobstar.common.error.ErrorCode;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final String PASSWORD = "correct-horse-battery";

    @Mock
    private UserRepository userRepository;

    @Mock
    private CompanyRepository companyRepository;

    @Mock
    private AuthOutboxRepository outboxRepository;

    @Mock
    private RefreshTokenService refreshTokenService;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);

    private JwtService jwtService;
    private AuthService service;

    @BeforeEach
    void setUp() throws Exception {
        JwtKeyProvider keyProvider = new JwtKeyProvider(new RSAKeyGenerator(2048)
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .keyIDFromThumbprint(true)
                .generate());
        jwtService = new JwtService(keyProvider, Duration.ofMinutes(15), Clock.systemUTC());
        service = new AuthService(
                userRepository,
                companyRepository,
                outboxRepository,
                passwordEncoder,
                jwtService,
                refreshTokenService,
                JsonMapper.builder().build());
    }

    private RegisterRequest userRequest(String email) {
        return new RegisterRequest(email, PASSWORD, "  Jane Doe ", Role.USER, null);
    }

    private RegisterRequest hrRequest() {
        return new RegisterRequest("hr@acme.com", PASSWORD, "Hana HR", Role.HR, new CompanyRequest(" Acme ", "TAX-1"));
    }

    private User storedUser(Role role, UserStatus status) {
        User user = new User();
        user.setEmail("jane@example.com");
        user.setFullName("Jane Doe");
        user.setPasswordHash(passwordEncoder.encode(PASSWORD));
        user.setRole(role);
        user.setStatus(status);
        return user;
    }

    private void stubSave() {
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private ApiException thrownBy(Runnable action) {
        return (ApiException) catchThrowable(action);
    }

    private Throwable catchThrowable(Runnable action) {
        try {
            action.run();
        } catch (Throwable t) {
            return t;
        }
        throw new AssertionError("Expected an exception");
    }

    @Test
    void registerUserIsActiveWithNormalizedEmailAndHashedPassword() {
        stubSave();

        UserResponse response = service.register(userRequest("  Jane@Example.COM "));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userRepository).saveAndFlush(saved.capture());
        assertThat(response.email()).isEqualTo("jane@example.com");
        assertThat(response.fullName()).isEqualTo("Jane Doe");
        assertThat(response.status()).isEqualTo(UserStatus.ACTIVE);
        assertThat(response.companyId()).isNull();
        assertThat(saved.getValue().getPasswordHash()).isNotEqualTo(PASSWORD);
        assertThat(passwordEncoder.matches(PASSWORD, saved.getValue().getPasswordHash())).isTrue();
        verify(companyRepository, never()).saveAndFlush(any());
    }

    @Test
    void registerHrIsPendingAndLinkedToNewUnverifiedCompany() {
        stubSave();
        when(companyRepository.saveAndFlush(any(Company.class))).thenAnswer(invocation -> invocation.getArgument(0));

        UserResponse response = service.register(hrRequest());

        ArgumentCaptor<Company> company = ArgumentCaptor.forClass(Company.class);
        verify(companyRepository).saveAndFlush(company.capture());
        assertThat(response.status()).isEqualTo(UserStatus.PENDING);
        assertThat(response.role()).isEqualTo(Role.HR);
        assertThat(response.companyId()).isEqualTo(company.getValue().getId());
        assertThat(company.getValue().getName()).isEqualTo("Acme");
        assertThat(company.getValue().isVerified()).isFalse();
    }

    @Test
    void registerWritesUserRegisteredOutboxEventWithoutPasswordHash() {
        stubSave();

        UserResponse response = service.register(userRequest("jane@example.com"));

        ArgumentCaptor<AuthOutboxEvent> event = ArgumentCaptor.forClass(AuthOutboxEvent.class);
        verify(outboxRepository).save(event.capture());
        assertThat(event.getValue().getTopic()).isEqualTo("user.events");
        assertThat(event.getValue().getEventType()).isEqualTo("USER_REGISTERED");
        assertThat(event.getValue().getAggregateId()).isEqualTo(response.id().toString());
        assertThat(event.getValue().getPayload())
                .contains("\"producer\":\"auth-service\"", response.id().toString())
                .doesNotContain("password", "$2");
    }

    @Test
    void registerRejectsAdminRole() {
        RegisterRequest request = new RegisterRequest("a@b.com", PASSWORD, "Admin", Role.ADMIN, null);

        assertThat(thrownBy(() -> service.register(request)).code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void registerHrWithoutCompanyIsRejected() {
        RegisterRequest request = new RegisterRequest("hr@acme.com", PASSWORD, "Hana", Role.HR, null);

        assertThat(thrownBy(() -> service.register(request)).code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void registerUserWithCompanyIsRejected() {
        RegisterRequest request = new RegisterRequest("u@b.com", PASSWORD, "User", Role.USER, new CompanyRequest("Acme", null));

        assertThat(thrownBy(() -> service.register(request)).code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void registerDuplicateEmailIsConflict() {
        when(userRepository.existsByEmail("jane@example.com")).thenReturn(true);

        assertThat(thrownBy(() -> service.register(userRequest("Jane@Example.com"))).code()).isEqualTo(ErrorCode.CONFLICT);
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void registerRaceOnUniqueIndexIsConflict() {
        when(userRepository.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException("uq_users_email"));

        assertThat(thrownBy(() -> service.register(userRequest("jane@example.com"))).code()).isEqualTo(ErrorCode.CONFLICT);
        verify(outboxRepository, never()).save(any());
    }

    @Test
    void registerDuplicateTaxCodeIsConflict() {
        when(companyRepository.saveAndFlush(any(Company.class))).thenThrow(new DataIntegrityViolationException("uq_companies_tax_code"));

        assertThat(thrownBy(() -> service.register(hrRequest())).code()).isEqualTo(ErrorCode.CONFLICT);
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void loginReturnsVerifiableAccessTokenAndRefreshToken() {
        User user = storedUser(Role.USER, UserStatus.ACTIVE);
        when(userRepository.findByEmail("jane@example.com")).thenReturn(Optional.of(user));
        when(refreshTokenService.issue(user.getId())).thenReturn("refresh-token");

        AuthResponse response = service.login(new LoginRequest(" Jane@Example.com", PASSWORD));

        assertThat(response.refreshToken()).isEqualTo("refresh-token");
        assertThat(jwtService.verify(response.accessToken()).getSubject()).isEqualTo(user.getId().toString());
        assertThat(response.user().email()).isEqualTo("jane@example.com");
    }

    @Test
    void loginWrongPasswordAndUnknownEmailGiveSameError() {
        when(userRepository.findByEmail("jane@example.com")).thenReturn(Optional.of(storedUser(Role.USER, UserStatus.ACTIVE)));
        when(userRepository.findByEmail("ghost@example.com")).thenReturn(Optional.empty());

        ApiException wrongPassword = thrownBy(() -> service.login(new LoginRequest("jane@example.com", "bad-password")));
        ApiException unknownEmail = thrownBy(() -> service.login(new LoginRequest("ghost@example.com", PASSWORD)));

        assertThat(wrongPassword.code()).isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(unknownEmail.code()).isEqualTo(ErrorCode.UNAUTHORIZED);
        assertThat(wrongPassword.getMessage()).isEqualTo(unknownEmail.getMessage());
    }

    @Test
    void loginPendingHrIsForbidden() {
        when(userRepository.findByEmail("jane@example.com")).thenReturn(Optional.of(storedUser(Role.HR, UserStatus.PENDING)));

        assertThat(thrownBy(() -> service.login(new LoginRequest("jane@example.com", PASSWORD))).code())
                .isEqualTo(ErrorCode.FORBIDDEN);
        verify(refreshTokenService, never()).issue(any());
    }

    @Test
    void loginLockedUserIsForbidden() {
        when(userRepository.findByEmail("jane@example.com")).thenReturn(Optional.of(storedUser(Role.USER, UserStatus.LOCKED)));

        assertThat(thrownBy(() -> service.login(new LoginRequest("jane@example.com", PASSWORD))).code())
                .isEqualTo(ErrorCode.FORBIDDEN);
    }

    @Test
    void loginPendingHrWithWrongPasswordDoesNotRevealStatus() {
        when(userRepository.findByEmail("jane@example.com")).thenReturn(Optional.of(storedUser(Role.HR, UserStatus.PENDING)));

        assertThat(thrownBy(() -> service.login(new LoginRequest("jane@example.com", "bad-password"))).code())
                .isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    void refreshRotatesTokenAndIssuesNewAccessToken() {
        User user = storedUser(Role.USER, UserStatus.ACTIVE);
        when(refreshTokenService.consume("old")).thenReturn(Optional.of(user.getId()));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(refreshTokenService.issue(user.getId())).thenReturn("new");

        AuthResponse response = service.refresh(new RefreshRequest("old"));

        assertThat(response.refreshToken()).isEqualTo("new");
        assertThat(jwtService.verify(response.accessToken()).getSubject()).isEqualTo(user.getId().toString());
    }

    @Test
    void refreshWithUnknownOrReusedTokenIsUnauthorized() {
        when(refreshTokenService.consume("used")).thenReturn(Optional.empty());

        assertThat(thrownBy(() -> service.refresh(new RefreshRequest("used"))).code()).isEqualTo(ErrorCode.UNAUTHORIZED);
        verify(refreshTokenService, never()).issue(any());
    }

    @Test
    void refreshForLockedUserIsForbidden() {
        User user = storedUser(Role.USER, UserStatus.LOCKED);
        when(refreshTokenService.consume("old")).thenReturn(Optional.of(user.getId()));
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertThat(thrownBy(() -> service.refresh(new RefreshRequest("old"))).code()).isEqualTo(ErrorCode.FORBIDDEN);
        verify(refreshTokenService, never()).issue(any());
    }

    @Test
    void refreshForDeletedUserIsUnauthorized() {
        UUID userId = UUID.randomUUID();
        when(refreshTokenService.consume("old")).thenReturn(Optional.of(userId));
        when(userRepository.findById(userId)).thenReturn(Optional.empty());

        assertThat(thrownBy(() -> service.refresh(new RefreshRequest("old"))).code()).isEqualTo(ErrorCode.UNAUTHORIZED);
    }
}
