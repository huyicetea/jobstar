package com.jobstar.auth.model.event;

import com.jobstar.auth.model.enums.Role;
import java.util.UUID;

public record UserRegisteredData(
        UUID userId,
        String email,
        String fullName,
        Role role,
        UUID companyId) {
}
