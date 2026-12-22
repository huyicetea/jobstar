package com.jobstar.auth.service;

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
import com.jobstar.auth.model.event.UserRegisteredData;
import com.jobstar.auth.repository.AuthOutboxRepository;
import com.jobstar.auth.repository.CompanyRepository;
import com.jobstar.auth.repository.UserRepository;
import com.jobstar.auth.security.JwtService;
import com.jobstar.common.error.ApiException;
import com.jobstar.common.error.ErrorCode;
import com.jobstar.common.event.EventEnvelope;
import java.util.Locale;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class AuthService {

    private static final String PRODUCER = "auth-service";
    private static final String USER_EVENTS_TOPIC = "user.events";
    private static final String USER_REGISTERED = "USER_REGISTERED";
    private static final String INVALID_CREDENTIALS = "Invalid email or password";

    private final UserRepository userRepository;
    private final CompanyRepository companyRepository;
    private final AuthOutboxRepository outboxRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final RefreshTokenService refreshTokenService;
    private final ObjectMapper objectMapper;
    private final String unknownUserHash;

    public AuthService(
            UserRepository userRepository,
            CompanyRepository companyRepository,
            AuthOutboxRepository outboxRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            RefreshTokenService refreshTokenService,
            ObjectMapper objectMapper) {
        this.userRepository = userRepository;
        this.companyRepository = companyRepository;
        this.outboxRepository = outboxRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.refreshTokenService = refreshTokenService;
        this.objectMapper = objectMapper;
        this.unknownUserHash = passwordEncoder.encode("unknown-user-placeholder");
    }

    @Transactional
    public UserResponse register(RegisterRequest request) {
        validateRoleAndCompany(request);
        String email = normalizeEmail(request.email());
        if (userRepository.existsByEmail(email)) {
            throw emailOrCompanyTaken();
        }
        try {
            Company company = request.role() == Role.HR ? createCompany(request.company()) : null;
            User user = new User();
            user.setEmail(email);
            user.setFullName(request.fullName().trim());
            user.setPasswordHash(passwordEncoder.encode(request.password()));
            user.setRole(request.role());
            user.setStatus(request.role() == Role.HR ? UserStatus.PENDING : UserStatus.ACTIVE);
            user.setCompanyId(company == null ? null : company.getId());
            User saved = userRepository.saveAndFlush(user);
            outboxRepository.save(userRegisteredEvent(saved));
            return UserResponse.from(saved);
        } catch (DataIntegrityViolationException e) {
            throw emailOrCompanyTaken();
        }
    }

    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(normalizeEmail(request.email())).orElse(null);
        String hash = user == null ? unknownUserHash : user.getPasswordHash();
        boolean passwordMatches = passwordEncoder.matches(request.password(), hash);
        if (user == null || !passwordMatches) {
            throw new ApiException(ErrorCode.UNAUTHORIZED, INVALID_CREDENTIALS);
        }
        requireActive(user);
        return issueTokens(user);
    }

    @Transactional(readOnly = true)
    public AuthResponse refresh(RefreshRequest request) {
        UUID userId = refreshTokenService.consume(request.refreshToken())
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "Invalid or expired refresh token"));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(ErrorCode.UNAUTHORIZED, "Invalid or expired refresh token"));
        requireActive(user);
        return issueTokens(user);
    }

    private void validateRoleAndCompany(RegisterRequest request) {
        if (request.role() != Role.USER && request.role() != Role.HR) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "role must be USER or HR");
        }
        if (request.role() == Role.HR && request.company() == null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "company is required for HR");
        }
        if (request.role() == Role.USER && request.company() != null) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, "company is only allowed for HR");
        }
    }

    private Company createCompany(CompanyRequest request) {
        Company company = new Company();
        company.setName(request.name().trim());
        company.setTaxCode(request.taxCode() == null || request.taxCode().isBlank() ? null : request.taxCode().trim());
        return companyRepository.saveAndFlush(company);
    }

    private void requireActive(User user) {
        if (user.getStatus() == UserStatus.PENDING) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Account is pending approval");
        }
        if (user.getStatus() == UserStatus.LOCKED) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Account is locked");
        }
    }

    private AuthResponse issueTokens(User user) {
        JwtService.IssuedToken accessToken = jwtService.issueAccessToken(user);
        String refreshToken = refreshTokenService.issue(user.getId());
        return new AuthResponse(accessToken.value(), refreshToken, UserResponse.from(user));
    }

    private AuthOutboxEvent userRegisteredEvent(User user) {
        UserRegisteredData data = new UserRegisteredData(
                user.getId(), user.getEmail(), user.getFullName(), user.getRole(), user.getCompanyId());
        EventEnvelope<UserRegisteredData> envelope = EventEnvelope.of(USER_REGISTERED, 1, PRODUCER, data);
        AuthOutboxEvent event = new AuthOutboxEvent();
        event.setTopic(USER_EVENTS_TOPIC);
        event.setAggregateId(user.getId().toString());
        event.setEventType(USER_REGISTERED);
        event.setPayload(objectMapper.writeValueAsString(envelope));
        return event;
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private ApiException emailOrCompanyTaken() {
        return new ApiException(ErrorCode.CONFLICT, "Email or company tax code is already registered");
    }
}
