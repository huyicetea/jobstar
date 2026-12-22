package com.jobstar.auth.model.dto.response;

import com.jobstar.auth.model.entity.User;
import com.jobstar.auth.model.enums.Role;
import com.jobstar.auth.model.enums.UserStatus;
import java.util.UUID;

public record UserResponse(
        UUID id,
        String email,
        String fullName,
        Role role,
        UserStatus status,
        UUID companyId) {

    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getRole(),
                user.getStatus(),
                user.getCompanyId());
    }
}
